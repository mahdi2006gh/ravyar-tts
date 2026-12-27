#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <vector>

#ifdef __ANDROID__
#include <jni.h>
#endif

extern "C" {
#include "rnnoise.h"
}

namespace {

constexpr float kPi = 3.14159265358979323846f;
constexpr float kSr = 24000.0f;
constexpr int   kRnnFrame48 = 480;   // 10ms @ 48kHz
constexpr int   kRnnFrame24 = 240;   // 10ms @ 24kHz
constexpr int   kDryDelay24 = 255;   // Exact linear-phase delay: (15 + 480 + 15) / 2 = 255 @ 24kHz
constexpr float kRnnScaleIn  = 16384.0f;        // -6 dB headroom
constexpr float kRnnScaleOut = 1.0f / 16384.0f; // unity gain match

constexpr float kFir31[31] = {
    -0.00029206f,  0.00091867f,  0.00156069f, -0.00265416f, -0.00471736f,
     0.00539621f,  0.01119463f, -0.00897603f, -0.02325342f,  0.01291927f,
     0.04559327f, -0.01653104f, -0.09424571f,  0.01907574f,  0.31408797f,
     0.47984666f,  0.31408797f,  0.01907574f, -0.09424571f, -0.01653104f,
     0.04559327f,  0.01291927f, -0.02325342f, -0.00897603f,  0.01119463f,
     0.00539621f, -0.00471736f, -0.00265416f,  0.00156069f,  0.00091867f,
    -0.00029206f
};

struct Biquad {
    float b0 = 1.f, b1 = 0.f, b2 = 0.f, a1 = 0.f, a2 = 0.f;
    float z1 = 0.f, z2 = 0.f;

    void reset() { z1 = z2 = 0.f; }

    inline float process(float x) {
        float y = b0 * x + z1;
        z1 = b1 * x - a1 * y + z2;
        z2 = b2 * x - a2 * y;
        return y;
    }

    void norm(float a0, float nb0, float nb1, float nb2, float na1, float na2) {
        float inv = 1.0f / a0;
        b0 = nb0 * inv; b1 = nb1 * inv; b2 = nb2 * inv;
        a1 = na1 * inv; a2 = na2 * inv;
    }

    void set_highpass(float sr, float fc, float q) {
        float w = 2.0f * kPi * fc / sr, c = std::cos(w), a = std::sin(w) / (2.0f * q);
        norm(1.f + a, (1.f + c) * 0.5f, -(1.f + c), (1.f + c) * 0.5f, -2.f * c, 1.f - a);
    }

    void set_peaking(float sr, float fc, float q, float db) {
        float A = std::pow(10.0f, db / 40.0f);
        float w = 2.0f * kPi * fc / sr, c = std::cos(w), a = std::sin(w) / (2.0f * q);
        norm(1.f + a / A, 1.f + a * A, -2.f * c, 1.f - a * A, -2.f * c, 1.f - a / A);
    }

    void set_highshelf(float sr, float fc, float db) {
        float A = std::pow(10.0f, db / 40.0f);
        float w = 2.0f * kPi * fc / sr, c = std::cos(w), s = std::sin(w);
        float alpha = s * 0.5f * std::sqrt(2.0f);
        float tsa = 2.0f * std::sqrt(A) * alpha;
        norm(
            (A + 1.f) - (A - 1.f) * c + tsa,
            A * ((A + 1.f) + (A - 1.f) * c + tsa),
            -2.f * A * ((A - 1.f) + (A + 1.f) * c),
            A * ((A + 1.f) + (A - 1.f) * c - tsa),
            2.f * ((A - 1.f) - (A + 1.f) * c),
            (A + 1.f) - (A - 1.f) * c - tsa
        );
    }
};

class RavyarVersionBDsp {
public:
    explicit RavyarVersionBDsp(int profile = 0) {
        rnn_ = rnnoise_create(nullptr);
        reset(profile);
    }

    ~RavyarVersionBDsp() {
        if (rnn_) {
            rnnoise_destroy(rnn_);
            rnn_ = nullptr;
        }
    }

    void reset(int profile) {
        profile_ = profile;
        if (rnn_) {
            rnnoise_destroy(rnn_);
            rnn_ = rnnoise_create(nullptr);
        }

        if (rnn_) {
            float zeros[kRnnFrame48] = {0.0f};
            float dummy[kRnnFrame48] = {0.0f};
            for (int f = 0; f < 10; ++f) rnnoise_process_frame(rnn_, dummy, zeros);
        }

        std::memset(up_hist_, 0, sizeof(up_hist_));
        std::memset(dn_hist_, 0, sizeof(dn_hist_));
        std::memset(in48_buf_, 0, sizeof(in48_buf_));
        in48_pos_ = 0;

        std::memset(dry_ring_, 0, sizeof(dry_ring_));
        dry_wr_ = dry_rd_ = dry_count_ = 0;

        discard_left_ = kDryDelay24;
        fade_pos_ = 0;
        total_in_ = 0;
        total_out_ = 0;

        hpf_.reset(); demud_.reset(); pres_.reset(); air_.reset();

        if (profile == 2) {
            // voice2 (مرد)
            hpf_.set_highpass(kSr, 75.0f, 0.7071f);
            demud_.set_peaking(kSr, 280.0f, 1.0f, -1.5f);
            pres_.set_peaking(kSr, 3000.0f, 0.9f, +2.0f);
            air_.set_highshelf(kSr, 5000.0f, +1.0f);
        } else {
            // voice1 (زن)
            hpf_.set_highpass(kSr, 85.0f, 0.7071f);
            demud_.set_peaking(kSr, 300.0f, 1.0f, -2.2f);
            pres_.set_peaking(kSr, 3200.0f, 0.9f, +2.6f);
            air_.set_highshelf(kSr, 5000.0f, +1.5f);
        }
    }

    void process(const float* in, int n, std::vector<float>& out, bool bypass_eq = false) {
        out.clear();
        if (n <= 0) return;
        if (profile_ == 0 || !rnn_) {
            out.assign(in, in + n);
            return;
        }
        out.reserve(static_cast<size_t>(n + kRnnFrame24));
        total_in_ += n;
        feed_samples(in, n, out, false, bypass_eq);
    }

    void flush(std::vector<float>& out, bool bypass_eq = false) {
        out.clear();
        if (profile_ == 0 || !rnn_) return;
        int64_t remaining = total_in_ - total_out_;
        if (remaining <= 0) return;
        int pad = static_cast<int>(remaining) + kDryDelay24 + kRnnFrame24;
        std::vector<float> zeros(static_cast<size_t>(pad), 0.0f);
        out.reserve(static_cast<size_t>(remaining + kRnnFrame24));
        feed_samples(zeros.data(), pad, out, true, bypass_eq);
        if (static_cast<int64_t>(out.size()) > remaining) {
            out.resize(static_cast<size_t>(remaining));
        }
        total_out_ += static_cast<int64_t>(out.size());
    }

private:
    static constexpr int kRingCap = 2048;
    static constexpr int kFadeLen = 192; // 8ms @ 24kHz

    void push_dry(float s) {
        dry_ring_[dry_wr_] = s;
        dry_wr_ = (dry_wr_ + 1) & (kRingCap - 1);
        if (dry_count_ < kRingCap) ++dry_count_;
    }

    float pop_dry() {
        if (dry_count_ <= 0) return 0.0f;
        float s = dry_ring_[dry_rd_];
        dry_rd_ = (dry_rd_ + 1) & (kRingCap - 1);
        --dry_count_;
        return s;
    }

    void feed_samples(const float* in, int n, std::vector<float>& out, bool is_flush, bool bypass_eq) {
        for (int i = 0; i < n; ++i) {
            float x = std::clamp(in[i], -1.0f, 1.0f);
            if (!is_flush) push_dry(x);

            for (int k = 15; k > 0; --k) up_hist_[k] = up_hist_[k - 1];
            up_hist_[0] = x;

            float even48 = 0.0f;
            for (int m = 0; m < 16; ++m) even48 += (2.0f * kFir31[2 * m]) * up_hist_[m];
            float odd48 = 0.0f;
            for (int m = 0; m < 15; ++m) odd48 += (2.0f * kFir31[2 * m + 1]) * up_hist_[m];

            in48_buf_[in48_pos_++] = even48 * kRnnScaleIn;
            in48_buf_[in48_pos_++] = odd48 * kRnnScaleIn;

            if (in48_pos_ == kRnnFrame48) {
                float out48[kRnnFrame48];
                rnnoise_process_frame(rnn_, out48, in48_buf_);
                in48_pos_ = 0;

                for (int j = 0; j < kRnnFrame24; ++j) {
                    float s0 = out48[2 * j] * kRnnScaleOut;
                    float s1 = out48[2 * j + 1] * kRnnScaleOut;

                    for (int k = 30; k > 0; --k) dn_hist_[k] = dn_hist_[k - 1];
                    dn_hist_[0] = s0;
                    float wet = 0.0f;
                    for (int k = 0; k < 31; ++k) wet += kFir31[k] * dn_hist_[k];

                    for (int k = 30; k > 0; --k) dn_hist_[k] = dn_hist_[k - 1];
                    dn_hist_[0] = s1;

                    if (discard_left_ > 0) {
                        --discard_left_;
                        continue;
                    }

                    float dry = pop_dry();
                    float y = 0.75f * wet + 0.25f * dry;

                    if (!bypass_eq) {
                        y = air_.process(pres_.process(demud_.process(hpf_.process(y))));
                        if (fade_pos_ < kFadeLen) {
                            float t = static_cast<float>(fade_pos_) / static_cast<float>(kFadeLen);
                            y *= 0.5f * (1.0f - std::cos(kPi * t));
                            ++fade_pos_;
                        }
                        y = 0.96f * std::tanh(y / 0.96f);
                    }

                    if (!is_flush) ++total_out_;
                    out.push_back(y);
                }
            }
        }
    }

    DenoiseState* rnn_ = nullptr;
    int profile_ = 0;
    float up_hist_[16] = {0.f};
    float dn_hist_[31] = {0.f};
    float in48_buf_[kRnnFrame48] = {0.f};
    int in48_pos_ = 0;

    float dry_ring_[kRingCap] = {0.f};
    int dry_wr_ = 0, dry_rd_ = 0, dry_count_ = 0;

    int discard_left_ = kDryDelay24;
    int fade_pos_ = 0;
    int64_t total_in_ = 0;
    int64_t total_out_ = 0;

    Biquad hpf_, demud_, pres_, air_;
};

} // namespace

#ifdef __ANDROID__
extern "C" {

JNIEXPORT jlong JNICALL
Java_com_ganji_tts_RavyarNativeDsp_nativeCreate(JNIEnv*, jclass, jint profile) {
    return reinterpret_cast<jlong>(new RavyarVersionBDsp(static_cast<int>(profile)));
}

JNIEXPORT void JNICALL
Java_com_ganji_tts_RavyarNativeDsp_nativeReset(JNIEnv*, jclass, jlong handle, jint profile) {
    if (!handle) return;
    reinterpret_cast<RavyarVersionBDsp*>(handle)->reset(static_cast<int>(profile));
}

JNIEXPORT jfloatArray JNICALL
Java_com_ganji_tts_RavyarNativeDsp_nativeProcess(JNIEnv* env, jclass, jlong handle, jfloatArray input) {
    if (!handle || !input) return input;
    jsize n = env->GetArrayLength(input);
    if (n <= 0) return env->NewFloatArray(0);
    jfloat* ptr = env->GetFloatArrayElements(input, nullptr);
    if (!ptr) return env->NewFloatArray(0);

    std::vector<float> out;
    reinterpret_cast<RavyarVersionBDsp*>(handle)->process(ptr, static_cast<int>(n), out);
    env->ReleaseFloatArrayElements(input, ptr, JNI_ABORT);

    jfloatArray res = env->NewFloatArray(static_cast<jsize>(out.size()));
    if (res && !out.empty()) {
        env->SetFloatArrayRegion(res, 0, static_cast<jsize>(out.size()), out.data());
    }
    return res;
}

JNIEXPORT jfloatArray JNICALL
Java_com_ganji_tts_RavyarNativeDsp_nativeFlush(JNIEnv* env, jclass, jlong handle) {
    if (!handle) return env->NewFloatArray(0);
    std::vector<float> out;
    reinterpret_cast<RavyarVersionBDsp*>(handle)->flush(out);
    jfloatArray res = env->NewFloatArray(static_cast<jsize>(out.size()));
    if (res && !out.empty()) {
        env->SetFloatArrayRegion(res, 0, static_cast<jsize>(out.size()), out.data());
    }
    return res;
}

JNIEXPORT void JNICALL
Java_com_ganji_tts_RavyarNativeDsp_nativeDestroy(JNIEnv*, jclass, jlong handle) {
    if (!handle) return;
    delete reinterpret_cast<RavyarVersionBDsp*>(handle);
}

} // extern "C"
#else
extern "C" {
int ravyar_selftest_stream(const float* in, int n, int profile, float* out, int bypass_eq) {
    RavyarVersionBDsp dsp(profile);
    std::vector<float> total, tmp;
    int chunk = 1920;
    for (int pos = 0; pos < n; pos += chunk) {
        int m = std::min(chunk, n - pos);
        dsp.process(in + pos, m, tmp, bypass_eq != 0);
        total.insert(total.end(), tmp.begin(), tmp.end());
    }
    dsp.flush(tmp, bypass_eq != 0);
    total.insert(total.end(), tmp.begin(), tmp.end());
    int out_n = std::min(n, static_cast<int>(total.size()));
    if (out_n > 0) std::memcpy(out, total.data(), static_cast<size_t>(out_n) * sizeof(float));
    return static_cast<int>(total.size());
}
}
#endif
