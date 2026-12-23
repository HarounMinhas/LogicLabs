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

namespace {
std::atomic<int> run_state{1}; // 0 pending/running, 1 complete, 2 failed
std::atomic<bool> started{false}, finished{true}, limit{false}, error{false}, fatal{false};
std::atomic<int> max_points{0};
std::mutex log_lock;
std::string log_buffer;
bool initialized = false;
bool loaded_circuit = false;

int message(char* raw, int, void*) {
    if (!raw) return 0;
    std::string s(raw);
    std::string lower = s;
    std::transform(lower.begin(), lower.end(), lower.begin(), [](unsigned char ch){return static_cast<char>(std::tolower(ch));});
    if (lower.find("error:") != std::string::npos || lower.find("simulation(s) aborted") != std::string::npos ||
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
int init_data(pvecinfoall, int, void*) { return 0; }
int controlled_exit(int, bool, bool, int, void*) {
    fatal.store(true); error.store(true); run_state.store(2); return 0;
}
int data(pvecvaluesall vals, int, int, void*) {
    if (vals && vals->vecindex >= max_points.load()) limit.store(true);
    return 0;
}
// ngspice 47 calls with false on entry, true on exit (fl_exited).
int bg(bool exited, int, void*) {
    if (!exited) started.store(true);
    else {
        finished.store(true);
        run_state.store(error.load() ? 2 : 1);
    }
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
bool clear_session() {
    if (fatal.load() || !finished.load() || (initialized && ngSpice_running())) return false;
    if (!initialized) return true;
    // The old vectors are invalidated only after JNI has copied them.
    command("destroy all");
    if (loaded_circuit) command("remcirc");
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
Java_com_logiclabs_core_spice_NativeSpice_start(JNIEnv* env, jobject, jobjectArray lines, jint maxPoints) {
    if (!lines || maxPoints < 1 || maxPoints > 100000 || !init() || !clear_session()) return JNI_FALSE;
    const jsize count = env->GetArrayLength(lines);
    if (count < 4 || count > 1100) return JNI_FALSE;
    std::vector<std::string> strings;
    strings.reserve(count);
    for (jsize i = 0; i < count; ++i) {
        auto line = static_cast<jstring>(env->GetObjectArrayElement(lines, i));
        if (env->ExceptionCheck() || !line) return JNI_FALSE;
        std::string s = utf(env, line);
        env->DeleteLocalRef(line);
        if (env->ExceptionCheck() || s.empty() || s.size() > 32768 || s.find_first_of("\r\n") != std::string::npos)
            return JNI_FALSE;
        strings.push_back(std::move(s));
    }
    if (strings.front() != "LogicLabs circuit" || strings.back() != ".end") return JNI_FALSE;
    std::vector<char*> ptrs;
    for (auto& s : strings) ptrs.push_back(s.data());
    ptrs.push_back(nullptr);
    { std::lock_guard<std::mutex> guard(log_lock); log_buffer.clear(); }
    error.store(false); limit.store(false); started.store(false); finished.store(true); run_state.store(0);
    max_points.store(maxPoints);
    if (ngSpice_Circ(ptrs.data()) != 0 || error.load() || fatal.load()) {
        run_state.store(2); return JNI_FALSE;
    }
    loaded_circuit = true;
    finished.store(false);
    if (command("bg_run") != 0) {
        finished.store(true); run_state.store(2); return JNI_FALSE;
    }
    return JNI_TRUE;
}

extern "C" JNIEXPORT jint JNICALL
Java_com_logiclabs_core_spice_NativeSpice_status(JNIEnv*, jobject) {
    if (limit.load()) return 3;
    if (fatal.load()) return 2;
    return run_state.load();
}
extern "C" JNIEXPORT jboolean JNICALL
Java_com_logiclabs_core_spice_NativeSpice_stop(JNIEnv*, jobject) {
    if (!initialized || fatal.load()) return JNI_FALSE;
    // A background thread can be scheduled after ngSpice_Command returns.
    for (int i = 0; i < 100 && !started.load() && !finished.load(); ++i)
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    if (finished.load()) return JNI_TRUE;
    if (!started.load() || command("bg_halt") != 0) return JNI_FALSE;
    for (int i = 0; i < 100 && !finished.load(); ++i)
        std::this_thread::sleep_for(std::chrono::milliseconds(10));
    return finished.load() && !ngSpice_running() ? JNI_TRUE : JNI_FALSE;
}
extern "C" JNIEXPORT jdoubleArray JNICALL
Java_com_logiclabs_core_spice_NativeSpice_vector(JNIEnv* env, jobject, jstring name, jboolean imaginary) {
    if (!finished.load() || error.load() || limit.load() || fatal.load() || !initialized || !name) return nullptr;
    auto n = vector_name(utf(env, name));
    if (n.empty() || n.size() > 64 || env->ExceptionCheck()) return nullptr;
    auto* v = ngGet_Vec_Info(n.data());
    if (!v || v->v_length < 1 || v->v_length > max_points.load()) return nullptr;
    if (imaginary && !v->v_compdata) return nullptr;
    if (!v->v_realdata && !v->v_compdata) return nullptr;
    jdoubleArray out = env->NewDoubleArray(v->v_length);
    if (!out) return nullptr;
    if (v->v_realdata && !imaginary) env->SetDoubleArrayRegion(out, 0, v->v_length, v->v_realdata);
    else {
        std::vector<double> copy(v->v_length);
        for (int i=0; i<v->v_length; ++i) copy[i] = imaginary ? v->v_compdata[i].cx_imag : v->v_compdata[i].cx_real;
        env->SetDoubleArrayRegion(out, 0, v->v_length, copy.data());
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
