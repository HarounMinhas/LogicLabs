#include <jni.h>
#include <ngspice/sharedspice.h>
#include <algorithm>
#include <atomic>
#include <cctype>
#include <mutex>
#include <string>
#include <vector>
#include <thread>
#include <chrono>
#include <cstring>
#include <climits>

namespace {
// Session fields are confined to the engine dispatcher. Only atomics and the
// bounded diagnostic buffer are shared with the ngspice background callback.
enum State { RUNNING, COMPLETE, FAILED, LIMITED, CANCELLED, IDLE };
constexpr int MAX_VECTORS = 512;
constexpr int MAX_VALUES = 2'000'000;
std::atomic<bool> finished{true}, limit{false}, error{false}, fatal{false}, cancelled{false};
std::atomic<int> points{0};
int state = IDLE;
int max_points = 0, copied = 0;
bool join_pending = false;
std::chrono::steady_clock::time_point deadline;
std::mutex log_lock;
std::string log_buffer;
bool initialized = false;
bool loaded_circuit = false;

int message(char* raw, int, void*) {
    if (!raw) return 0;
    std::string s(raw, strnlen(raw, 16384));
    std::string lower = s;
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char ch){return static_cast<char>(std::tolower(ch));});
    if (lower.find("error:") != std::string::npos || lower.find("simulation(s) aborted") != std::string::npos ||
        lower.find("instance line, ignored") != std::string::npos || lower.find("error on line") != std::string::npos ||
        lower.find("timestep too small") != std::string::npos || lower.find("no convergence") != std::string::npos)
        error.store(true);
    std::lock_guard<std::mutex> guard(log_lock);
    if (log_buffer.size() < 16384) {
        for (char ch : s) {
            if (log_buffer.size() >= 16383) break;
            log_buffer.push_back(static_cast<unsigned char>(ch) < 128 ? ch : '?');
        }
        log_buffer.push_back('\n');
    }
    return 0;
}
int stat(char*, int, void*) { return 0; }
int init_data(pvecinfoall plot, int, void*) {
    if (!plot || plot->veccount < 1 || plot->veccount > MAX_VECTORS) limit.store(true);
    return 0;
}
int controlled_exit(int, bool, bool, int, void*) {
    fatal.store(true);
    error.store(true);
    return 0;
}
int data(pvecvaluesall vals, int count, int, void*) {
    if (!vals || count < 1 || count > MAX_VECTORS || vals->vecindex < 0 ||
        vals->vecindex >= max_points || vals->vecindex >= MAX_VALUES / count ||
        std::chrono::steady_clock::now() >= deadline) limit.store(true);
    if (vals && vals->vecindex >= 0 && vals->vecindex < INT_MAX)
        points.store(vals->vecindex + 1);
    // The pinned patch consumes this on the worker, without re-entering ngspice.
    return limit.load() || cancelled.load() ? 1 : 0;
}
int bg(bool exited, int, void*) {
    if (exited) finished.store(true);
    return 0;
}
int command(const char* cmd) {
    std::vector<char> buf(cmd, cmd + std::char_traits<char>::length(cmd) + 1);
    return ngSpice_Command(buf.data());
}
bool init() {
    if (fatal.load()) return false;
    if (initialized) return true;
    ngSpice_nospinit();
    ngSpice_nospiceinit();
    initialized = ngSpice_Init(message, stat, controlled_exit, data, init_data, bg, nullptr) == 0;
    return initialized && !fatal.load();
}
bool join_worker() {
    if (fatal.load() || !finished.load()) return false;
    if (!join_pending) return true;
    // bg_halt is issued only after the exit callback. The patched pthread
    // implementation joins the worker before any vector read or teardown.
    if (command("bg_halt") != 0 || ngSpice_running() || fatal.load()) {
        fatal.store(true);
        return false;
    }
    join_pending = false;
    if (std::chrono::steady_clock::now() >= deadline) limit.store(true);
    state = limit.load() ? LIMITED : cancelled.load() ? CANCELLED : error.load() ? FAILED : COMPLETE;
    return true;
}
bool clear_session() {
    if (!join_worker()) return false;
    state = IDLE;
    copied = 0;
    points.store(0);
    if (!initialized) return true;
    if (command("destroy all") != 0 || (loaded_circuit && command("remcirc") != 0)) return false;
    loaded_circuit = false;
    return !fatal.load();
}
std::string utf(JNIEnv* env, jstring input) {
    if (!input) return {};
    const char* text = env->GetStringUTFChars(input, nullptr);
    if (!text) return {};
    std::string copy(text);
    env->ReleaseStringUTFChars(input, text);
    return copy;
}
std::string vector_name(std::string s) {
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char ch){return static_cast<char>(std::tolower(ch));});
    if (s.size() > 3 && s.back() == ')') {
        if (s.rfind("v(", 0) == 0) return s.substr(2, s.size()-3);
        if (s.rfind("i(", 0) == 0) return s.substr(2, s.size()-3) + "#branch";
    }
    return s;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_logiclabs_core_spice_NativeSpice_start(JNIEnv* env, jobject, jobjectArray lines, jint maxPoints, jint timeoutMs) {
    if (!init() || !clear_session()) return JNI_FALSE;
    { std::lock_guard<std::mutex> guard(log_lock); log_buffer.clear(); }
    state = FAILED;
    if (!lines || maxPoints < 1 || maxPoints > 100000 || timeoutMs < 1 || timeoutMs > 30000) return JNI_FALSE;
    deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeoutMs);
    size_t bytes = 0;
    const jsize count = env->GetArrayLength(lines);
    if (count < 4 || count > 1100) return JNI_FALSE;
    std::vector<std::string> strings;
    strings.reserve(count);
    for (jsize i = 0; i < count; ++i) {
        auto line = static_cast<jstring>(env->GetObjectArrayElement(lines, i));
        if (env->ExceptionCheck() || !line) return JNI_FALSE;
        if (env->GetStringLength(line) > 32768) {
            env->DeleteLocalRef(line);
            return JNI_FALSE;
        }
        std::string s = utf(env, line);
        env->DeleteLocalRef(line);
        if (env->ExceptionCheck() || s.empty() || s.size() > 32768 || s.find_first_of("\r\n") != std::string::npos)
            return JNI_FALSE;
        bytes += s.size();
        if (bytes > 256 * 1024) { state = LIMITED; return JNI_FALSE; }
        strings.push_back(std::move(s));
    }
    if (strings.front() != "LogicLabs circuit" || strings.back() != ".end") return JNI_FALSE;
    std::vector<char*> ptrs;
    for (auto& s : strings) ptrs.push_back(s.data());
    ptrs.push_back(nullptr);
    error.store(false);
    limit.store(false);
    cancelled.store(false);
    max_points = maxPoints;
    // Even a rejected deck can leave a partially installed circuit.
    loaded_circuit = true;
    if (ngSpice_Circ(ptrs.data()) != 0 || error.load() || fatal.load()) return JNI_FALSE;
    if (std::chrono::steady_clock::now() >= deadline) { state = LIMITED; return JNI_FALSE; }
    finished.store(false);
    if (command("bg_run") != 0) {
        finished.store(true);
        return JNI_FALSE;
    }
    join_pending = true;
    state = RUNNING;
    return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_logiclabs_core_spice_NativeSpice_status(JNIEnv*, jobject) {
    if (fatal.load()) return FAILED;
    if (finished.load() && !join_worker()) return FAILED;
    return state;
}
extern "C" JNIEXPORT jint JNICALL
Java_com_logiclabs_core_spice_NativeSpice_points(JNIEnv*, jobject) {
    return points.load();
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_logiclabs_core_spice_NativeSpice_stop(JNIEnv*, jobject) {
    if (fatal.load()) return JNI_FALSE;
    if (!initialized) return JNI_TRUE;
    if (join_pending) cancelled.store(true);
    for (int i = 0; i < 2000 && !finished.load() && !fatal.load(); ++i)
        std::this_thread::sleep_for(std::chrono::milliseconds(1));
    return join_worker() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_logiclabs_core_spice_NativeSpice_vector(JNIEnv* env, jobject, jstring name, jboolean imaginary) {
    if (state != COMPLETE || join_pending || fatal.load() || !name || env->GetStringLength(name) > 64)
        return nullptr;
    auto n = vector_name(utf(env, name));
    if (n.empty() || n.size() > 64 || env->ExceptionCheck()) return nullptr;
    auto* v = ngGet_Vec_Info(n.data());
    if (!v || v->v_length < 1 || v->v_length > max_points) return nullptr;
    if (imaginary && !v->v_compdata) return nullptr;
    if (!v->v_realdata && !v->v_compdata) return nullptr;
    if (v->v_length > MAX_VALUES - copied || std::chrono::steady_clock::now() >= deadline) {
        state = LIMITED;
        return nullptr;
    }
    copied += v->v_length;
    jdoubleArray out = env->NewDoubleArray(v->v_length);
    if (!out) return nullptr;
    if (v->v_realdata && !imaginary) env->SetDoubleArrayRegion(out, 0, v->v_length, v->v_realdata);
    else {
        double copy[512];
        for (int start = 0; start < v->v_length; start += 512) {
            const int count = std::min(512, v->v_length - start);
            for (int i = 0; i < count; ++i) {
                const auto& value = v->v_compdata[start + i];
                copy[i] = imaginary ? value.cx_imag : value.cx_real;
            }
            env->SetDoubleArrayRegion(out, start, count, copy);
            if (env->ExceptionCheck()) return nullptr;
        }
    }
    return out;
}
extern "C" JNIEXPORT jstring JNICALL
Java_com_logiclabs_core_spice_NativeSpice_diagnostics(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> guard(log_lock);
    return env->NewStringUTF(log_buffer.c_str());
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_logiclabs_core_spice_NativeSpice_clear(JNIEnv*, jobject) {
    return clear_session() ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_logiclabs_core_spice_NativeSpice_close(JNIEnv*, jobject) {
    if (!clear_session()) return JNI_FALSE;
    if (initialized && ngSpice_Reset() != 0) return JNI_FALSE;
    initialized = false;
    return !fatal.load();
}
