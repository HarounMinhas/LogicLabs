// One compiled deck per process. No shell, startup files, interactive commands or model files.
#include <ngspice/sharedspice.h>
#include <sys/resource.h>
#include <sys/prctl.h>
#include <signal.h>
#include <unistd.h>
#include <algorithm>
#include <cctype>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <new>
#include <string>
#include <vector>

namespace {
constexpr int limit = 20, failed = 21, invalid = 22, convergence = 23, controlled_exit = 24, memory_limit = 25;
constexpr int max_values = 2000000;
int max_points;
bool cap(int resource, rlim_t value) {
    rlimit bounds{value, value};
    return setrlimit(resource, &bounds) == 0;
}
int message(char* raw, int, void*) {
    if (!raw) return 0;
    std::string s(raw, strnlen(raw, 16384));
    std::transform(s.begin(), s.end(), s.begin(), [](unsigned char ch){ return std::tolower(ch); });
    for (auto phrase : {"out of memory", "cannot allocate", "can't allocate", "allocation failed"})
        if (s.find(phrase) != std::string::npos) _Exit(memory_limit);
    // A warning about a singular matrix alone can precede a successful retry.
    for (auto phrase : {"timestep too small", "no convergence", "iteration limit reached",
                        "failed to converge", "dc solution failed"})
        if (s.find(phrase) != std::string::npos) _Exit(convergence);
    for (auto phrase : {"error:", "error on line", "instance line, ignored", "simulation(s) aborted"})
        if (s.find(phrase) != std::string::npos) _Exit(failed);
    return 0;
}
int data(pvecvaluesall vals, int count, int, void*) {
    if (!vals || count < 1 || count > 512 || vals->vecindex < 0 ||
        vals->vecindex >= max_points || vals->vecindex >= max_values / count) _Exit(limit);
    return 0;
}
int plot(pvecinfoall info, int, void*) {
    if (!info || info->veccount < 1 || info->veccount > 512) _Exit(limit);
    return 0;
}
int on_exit(int, bool, bool, int, void*) { _Exit(controlled_exit); }

uint32_t number(uint32_t maximum) {
    uint32_t n = 0;
    for (int i = 0; i < 4; ++i) {
        int c = getchar();
        if (c == EOF) _Exit(invalid);
        n = n * 256 + c;
    }
    if (!n || n > maximum) _Exit(limit);
    return n;
}
std::string text(int maximum) {
    std::string s(number(maximum), ' ');
    if (fread(s.data(), 1, s.size(), stdin) != s.size() ||
        s.find_first_of("\r\n\0", 0, 3) != std::string::npos) _Exit(invalid);
    return s;
}
template<class T> void write_value(T value) {
    if (fwrite(&value, sizeof(value), 1, stdout) != 1) _Exit(failed);
}
}

int main() {
    // Limit only the disposable worker. Fail closed if any required guard is unavailable.
    if (prctl(PR_SET_PDEATHSIG, SIGKILL) || getppid() == 1 ||
        !cap(RLIMIT_AS, 256ULL << 20) || !cap(RLIMIT_CPU, 30) ||
        !cap(RLIMIT_FSIZE, 17ULL << 20) || !cap(RLIMIT_CORE, 0)) return invalid;
    alarm(30);
    std::set_new_handler([]{ _Exit(memory_limit); });
#ifdef LOGICLABS_TEST_FAULT
    // Compiled exclusively into host test executables, never selected by input.
#if LOGICLABS_TEST_FAULT == 1
    for (;;) pause();
#elif LOGICLABS_TEST_FAULT == 2
    void* memory = malloc(512ULL << 20);
    return memory ? failed : memory_limit;
#elif LOGICLABS_TEST_FAULT == 3
    abort();
#elif LOGICLABS_TEST_FAULT == 4
    return on_exit(1, false, false, 0, nullptr);
#elif LOGICLABS_TEST_FAULT == 5
    char diagnostic[] = "stderr Error: Timestep too small";
    return message(diagnostic, 0, nullptr);
#elif LOGICLABS_TEST_FAULT == 6
    char diagnostic[] = "stderr Error on line 3";
    return message(diagnostic, 0, nullptr);
#endif
#endif
    max_points = number(100000);
    std::vector<std::string> names(number(512));
    for (auto& name : names) {
        name = text(64);
        std::transform(name.begin(), name.end(), name.begin(), [](unsigned char c){ return std::tolower(c); });
        if (name.size() > 3 && name.back() == ')') {
            if (name.rfind("v(", 0) == 0) name = name.substr(2, name.size()-3);
            else if (name.rfind("i(", 0) == 0) name = name.substr(2, name.size()-3) + "#branch";
        }
    }
    std::vector<std::string> lines(number(1100));
    std::vector<char*> deck;
    size_t bytes = 0;
    for (auto& line : lines) {
        line = text(32768);
        bytes += line.size();
        if (bytes > 262144) return limit;
        deck.push_back(line.data());
    }
    if (getchar() != EOF || lines.size() < 4 || lines.front() != "LogicLabs circuit" ||
        lines.back() != ".end") return invalid;
    // Defense in depth: no control blocks, file directives, expressions or additional analyses.
    for (size_t i = 1; i + 1 < lines.size(); ++i) {
        const auto& line = lines[i];
        for (unsigned char ch : line)
            if (!std::isalnum(ch) && !std::strchr(" ._+-=(),", ch)) return invalid;
        if (i == lines.size() - 2) {
            if (line != ".op" && line.rfind(".tran ", 0) && line.rfind(".ac ", 0) &&
                line.rfind(".dc ", 0)) return invalid;
        } else if (i == lines.size() - 3) {
            if (line.rfind(".save ", 0)) return invalid;
        } else if (!std::strchr("RCLVIDQMJEGX", line.front()) &&
                   line.rfind(".model LL_", 0) &&
                   line.rfind(".subckt LL_SUBCKT_", 0) &&
                   line.rfind(".ends LL_SUBCKT_", 0)) {
            return invalid;
        }
    }
    deck.push_back(nullptr);
    ngSpice_nospinit();
    ngSpice_nospiceinit();
    if (ngSpice_Init(message, nullptr, on_exit, data, plot, nullptr, nullptr) ||
        ngSpice_Circ(deck.data())) return failed;
    char run[] = "run";
    if (ngSpice_Command(run)) return failed;
    int remaining = max_values;
    for (auto& name : names) {
        auto* v = ngGet_Vec_Info(name.data());
        if (!v || v->v_length < 1 || (!v->v_realdata && !v->v_compdata)) return failed;
        bool complex = v->v_compdata != nullptr;
        if (v->v_length > max_points || v->v_length > remaining / (complex ? 2 : 1)) return limit;
        remaining -= v->v_length * (complex ? 2 : 1);
        // Supported targets are little-endian. Negative length signals complex data.
        write_value<int32_t>(complex ? -v->v_length : v->v_length);
        for (int i = 0; i < v->v_length; ++i)
            write_value(complex ? v->v_compdata[i].cx_real : v->v_realdata[i]);
        if (complex) for (int i = 0; i < v->v_length; ++i) write_value(v->v_compdata[i].cx_imag);
    }
    return fflush(stdout) == 0 ? 0 : failed;
}
