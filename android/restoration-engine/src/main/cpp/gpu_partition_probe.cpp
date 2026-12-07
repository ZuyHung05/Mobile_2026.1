/*
 * Native GPU-partition probe for the TV1 restoration engine.
 *
 * The LiteRT Java API used by the engine exposes no delegate/partition counters. This probe uses
 * the C API that the AAR already exports, resolved at runtime with dlopen/dlsym:
 *
 *   1. TfLiteModelCreate maps the engine's existing MappedByteBuffer without copying it.
 *   2. The TfLiteInterpreterOptions gets an error reporter and a telemetry profiler.
 *   3. A GPU delegate is added with TfLiteGpuDelegateV2Create(nullptr). nullptr selects
 *      TfLiteGpuDelegateOptionsV2Default(), which is byte-for-byte the configuration the engine's
 *      Java GpuDelegate ends up with in the current setup. The Java-to-native bridge never writes
 *      is_precision_loss_allowed: the field keeps its default true even though the engine calls
 *      setPrecisionLossAllowed(false). That call only means the bridge does not override the
 *      inference preference to MIN_LATENCY/MIN_MEMORY_USAGE, so both paths resolve to the same
 *      effective options (is_precision_loss_allowed=true, ENABLE_QUANT, FAST_SINGLE_ANSWER and
 *      max_delegated_partitions=1). Maintenance warning: if the engine ever switches to
 *      setPrecisionLossAllowed(true), the bridge starts overriding the priority and this probe
 *      must be updated to match.
 *   4. TfLiteInterpreterCreate runs delegate preparation, which reports
 *      "GpuDelegate::DelegatePrepare" telemetry (exact number of original nodes delegated) and,
 *      when some nodes are unsupported, an error message containing the runtime total.
 *
 * The total graph op count is a build-time constant, verified against the packaged flatbuffer with
 * tools/count_tflite_ops.py (see kTotalOpCount below). When the runtime error message is present it
 * is cross-checked against both the telemetry count and the constant; any disagreement fails closed
 * with UNKNOWN instead of reporting a guessed partition.
 */

#include <dlfcn.h>
#include <jni.h>
#include <stdarg.h>
#include <stddef.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>

#include "tflite_telemetry_vendored.h"

namespace {

// Keep these values in sync with GpuPartitionProbe in RestorationEngine.java.
constexpr int kStatusTelemetry = 0;
constexpr int kStatusTelemetryReporter = 1;
constexpr int kStatusLibraryLoadFailed = 2;
constexpr int kStatusSymbolMissing = 3;
constexpr int kStatusModelCreateFailed = 4;
constexpr int kStatusGpuDelegateCreateFailed = 5;
constexpr int kStatusInterpreterCreateFailed = 6;
constexpr int kStatusTelemetryMissing = 7;
constexpr int kStatusInconsistentCounts = 8;
constexpr int kStatusBadModelBuffer = 9;
constexpr int kStatusInternalError = 10;

// Exact operator count of subgraph 0 of models/restoration/instructir-7d-fp32.tflite.
// Verify with: python3 android/restoration-engine/tools/count_tflite_ops.py \
//                    models/restoration/instructir-7d-fp32.tflite
constexpr size_t kTotalOpCount = 1387;

constexpr const char* kGpuPrepareSetting = "GpuDelegate::DelegatePrepare";

// Opaque LiteRT types from the stable C API.
struct TfLiteModel;
struct TfLiteInterpreter;
struct TfLiteInterpreterOptions;
struct TfLiteDelegate;

using ModelCreateFn = TfLiteModel* (*)(const void*, size_t);
using ModelDeleteFn = void (*)(TfLiteModel*);
using InterpreterOptionsCreateFn = TfLiteInterpreterOptions* (*)();
using InterpreterOptionsDeleteFn = void (*)(TfLiteInterpreterOptions*);
using ErrorReporterFn = void (*)(void*, const char*, va_list);
using SetErrorReporterFn = void (*)(TfLiteInterpreterOptions*, ErrorReporterFn, void*);
using SetTelemetryProfilerFn = void (*)(TfLiteInterpreterOptions*,
                                        TfLiteTelemetryProfilerStruct*);
using AddDelegateFn = void (*)(TfLiteInterpreterOptions*, TfLiteDelegate*);
using InterpreterCreateFn = TfLiteInterpreter* (*)(const TfLiteModel*,
                                                  const TfLiteInterpreterOptions*);
using InterpreterDeleteFn = void (*)(TfLiteInterpreter*);
using GpuDelegateCreateFn = TfLiteDelegate* (*)(const void*);
using GpuDelegateDeleteFn = void (*)(TfLiteDelegate*);
using GetNumNodesDelegatedFn = size_t (*)(const TfLiteTelemetryGpuDelegateSettings*);

struct Symbols {
  bool loaded = false;
  int load_status = kStatusInternalError;
  ModelCreateFn model_create = nullptr;
  ModelDeleteFn model_delete = nullptr;
  InterpreterOptionsCreateFn options_create = nullptr;
  InterpreterOptionsDeleteFn options_delete = nullptr;
  SetErrorReporterFn set_error_reporter = nullptr;
  SetTelemetryProfilerFn set_telemetry_profiler = nullptr;
  AddDelegateFn add_delegate = nullptr;
  InterpreterCreateFn interpreter_create = nullptr;
  InterpreterDeleteFn interpreter_delete = nullptr;
  GpuDelegateCreateFn gpu_delegate_create = nullptr;
  GpuDelegateDeleteFn gpu_delegate_delete = nullptr;
  GetNumNodesDelegatedFn get_num_nodes_delegated = nullptr;
};

Symbols LoadSymbols() {
  Symbols symbols;
  // These libraries ship in the LiteRT core/GPU AARs. Resolve by soname: the app's linker
  // namespace exposes them, and the Java runtime has normally loaded both already (via
  // CompatibilityList/GpuDelegate), so dlopen returns the existing handles.
  void* core = dlopen("libtensorflowlite_jni.so", RTLD_NOW);
  void* gpu = dlopen("libtensorflowlite_gpu_jni.so", RTLD_NOW);
  if (core == nullptr || gpu == nullptr) {
    symbols.load_status = kStatusLibraryLoadFailed;
    return symbols;
  }

  symbols.model_create =
      reinterpret_cast<ModelCreateFn>(dlsym(core, "TfLiteModelCreate"));
  symbols.model_delete =
      reinterpret_cast<ModelDeleteFn>(dlsym(core, "TfLiteModelDelete"));
  symbols.options_create = reinterpret_cast<InterpreterOptionsCreateFn>(
      dlsym(core, "TfLiteInterpreterOptionsCreate"));
  symbols.options_delete = reinterpret_cast<InterpreterOptionsDeleteFn>(
      dlsym(core, "TfLiteInterpreterOptionsDelete"));
  symbols.set_error_reporter = reinterpret_cast<SetErrorReporterFn>(
      dlsym(core, "TfLiteInterpreterOptionsSetErrorReporter"));
  symbols.set_telemetry_profiler = reinterpret_cast<SetTelemetryProfilerFn>(
      dlsym(core, "TfLiteInterpreterOptionsSetTelemetryProfiler"));
  symbols.add_delegate = reinterpret_cast<AddDelegateFn>(
      dlsym(core, "TfLiteInterpreterOptionsAddDelegate"));
  symbols.interpreter_create = reinterpret_cast<InterpreterCreateFn>(
      dlsym(core, "TfLiteInterpreterCreate"));
  symbols.interpreter_delete = reinterpret_cast<InterpreterDeleteFn>(
      dlsym(core, "TfLiteInterpreterDelete"));
  symbols.get_num_nodes_delegated = reinterpret_cast<GetNumNodesDelegatedFn>(
      dlsym(core, "TfLiteTelemetryGpuDelegateSettingsGetNumNodesDelegated"));
  symbols.gpu_delegate_create = reinterpret_cast<GpuDelegateCreateFn>(
      dlsym(gpu, "TfLiteGpuDelegateV2Create"));
  symbols.gpu_delegate_delete = reinterpret_cast<GpuDelegateDeleteFn>(
      dlsym(gpu, "TfLiteGpuDelegateV2Delete"));

  if (symbols.model_create == nullptr || symbols.model_delete == nullptr ||
      symbols.options_create == nullptr || symbols.options_delete == nullptr ||
      symbols.set_error_reporter == nullptr || symbols.set_telemetry_profiler == nullptr ||
      symbols.add_delegate == nullptr || symbols.interpreter_create == nullptr ||
      symbols.interpreter_delete == nullptr || symbols.get_num_nodes_delegated == nullptr ||
      symbols.gpu_delegate_create == nullptr || symbols.gpu_delegate_delete == nullptr) {
    symbols.load_status = kStatusSymbolMissing;
    return symbols;
  }

  symbols.loaded = true;
  symbols.load_status = kStatusInternalError;
  return symbols;
}

const Symbols& GetSymbols() {
  // Function-local static initialization is thread-safe in C++11 and later.
  static const Symbols symbols = LoadSymbols();
  return symbols;
}

struct ProbeState {
  GetNumNodesDelegatedFn get_num_nodes = nullptr;
  bool telemetry_seen = false;
  size_t gpu_nodes = 0;
  bool reporter_seen = false;
  size_t reporter_gpu = 0;
  size_t reporter_cpu = 0;
};

bool ParseUnsignedDecimal(const char* begin, const char* end, size_t* value) {
  if (begin == nullptr || end == nullptr || begin >= end || value == nullptr) return false;
  size_t result = 0;
  for (const char* cursor = begin; cursor < end; ++cursor) {
    if (*cursor < '0' || *cursor > '9') return false;
    const size_t digit = static_cast<size_t>(*cursor - '0');
    if (result > (SIZE_MAX - digit) / 10) return false;
    result = result * 10 + digit;
  }
  *value = result;
  return true;
}

// Parses the two counters from the GPU delegate's unsupported-node message:
//   "... N operations will run on the GPU, and the remaining M operations will run on the CPU."
// or, when nothing was delegated:
//   "No operations will run on the GPU, and all M operations will run on the CPU."
void ParseReporterCounts(const char* message, ProbeState* state) {
  if (message == nullptr || state == nullptr) return;

  const char* const cpu_marker = " operations will run on the CPU.";
  const char* const gpu_marker =
      " operations will run on the GPU, and the remaining ";
  const char* marker = strstr(message, gpu_marker);
  if (marker != nullptr) {
    const char* gpu_end = marker;
    const char* gpu_begin = gpu_end;
    while (gpu_begin > message && gpu_begin[-1] >= '0' && gpu_begin[-1] <= '9') --gpu_begin;

    const char* cpu_begin = marker + strlen(gpu_marker);
    const char* cpu_end = cpu_begin;
    while (*cpu_end >= '0' && *cpu_end <= '9') ++cpu_end;

    size_t gpu = 0;
    size_t cpu = 0;
    if (gpu_begin < gpu_end && cpu_begin < cpu_end &&
        strncmp(cpu_end, cpu_marker, strlen(cpu_marker)) == 0 &&
        ParseUnsignedDecimal(gpu_begin, gpu_end, &gpu) &&
        ParseUnsignedDecimal(cpu_begin, cpu_end, &cpu)) {
      state->reporter_seen = true;
      state->reporter_gpu = gpu;
      state->reporter_cpu = cpu;
    }
    return;
  }

  const char* const all_cpu_marker = "No operations will run on the GPU, and all ";
  marker = strstr(message, all_cpu_marker);
  if (marker != nullptr) {
    const char* cpu_begin = marker + strlen(all_cpu_marker);
    const char* cpu_end = cpu_begin;
    while (*cpu_end >= '0' && *cpu_end <= '9') ++cpu_end;
    size_t cpu = 0;
    if (cpu_begin < cpu_end &&
        strncmp(cpu_end, cpu_marker, strlen(cpu_marker)) == 0 &&
        ParseUnsignedDecimal(cpu_begin, cpu_end, &cpu)) {
      state->reporter_seen = true;
      state->reporter_gpu = 0;
      state->reporter_cpu = cpu;
    }
  }
}

}  // namespace

// C callbacks installed into the LiteRT profiler struct. They run synchronously on the probe
// thread. The profiler filters on setting_name/source, and every other callback is a no-op so the
// runtime can safely emit any telemetry event during interpreter creation.
extern "C" {

static void ProbeReportTelemetryEvent(TfLiteTelemetryProfilerStruct*, const char*, uint64_t) {}

static void ProbeReportTelemetryOpEvent(TfLiteTelemetryProfilerStruct*, const char*, int64_t,
                                        int64_t, uint64_t) {}

static void ProbeReportSettings(TfLiteTelemetryProfilerStruct* profiler, const char* setting_name,
                                const TfLiteTelemetrySettings* settings) {
  auto* state = static_cast<ProbeState*>(profiler->data);
  if (state == nullptr || setting_name == nullptr || settings == nullptr) return;
  if (settings->source != TFLITE_TELEMETRY_SOURCE_GPU) return;
  if (strcmp(setting_name, kGpuPrepareSetting) != 0) return;
  if (state->get_num_nodes == nullptr || settings->data == nullptr) return;
  state->telemetry_seen = true;
  state->gpu_nodes = state->get_num_nodes(
      static_cast<const TfLiteTelemetryGpuDelegateSettings*>(settings->data));
}

static uint32_t ProbeReportBeginOpInvokeEvent(TfLiteTelemetryProfilerStruct*, const char*, int64_t,
                                              int64_t) {
  return UINT32_MAX;
}

static void ProbeReportEndOpInvokeEvent(TfLiteTelemetryProfilerStruct*, uint32_t) {}

static void ProbeReportOpInvokeEvent(TfLiteTelemetryProfilerStruct*, const char*, uint64_t,
                                     int64_t, int64_t) {}

static void ProbeErrorReporter(void* user_data, const char* format, va_list args) {
  auto* state = static_cast<ProbeState*>(user_data);
  if (state == nullptr || format == nullptr) return;
  // The message ends with the two counters; keep enough room for a long unsupported-op list.
  char message[16384];
  vsnprintf(message, sizeof(message), format, args);
  message[sizeof(message) - 1] = '\0';
  ParseReporterCounts(message, state);
}

}  // extern "C"

namespace {

struct ProbeOutcome {
  int status = kStatusInternalError;
  size_t gpu_nodes = 0;
  size_t total_nodes = 0;
  size_t reporter_gpu = 0;
  size_t reporter_cpu = 0;
  bool telemetry_seen = false;
  bool reporter_seen = false;
};

ProbeOutcome RunProbe(const Symbols& symbols, const uint8_t* model_data, size_t model_size) {
  ProbeOutcome outcome;

  TfLiteModel* model = symbols.model_create(model_data, model_size);
  if (model == nullptr) {
    outcome.status = kStatusModelCreateFailed;
    return outcome;
  }

  TfLiteInterpreterOptions* options = symbols.options_create();
  if (options == nullptr) {
    symbols.model_delete(model);
    outcome.status = kStatusInternalError;
    return outcome;
  }

  ProbeState state;
  state.get_num_nodes = symbols.get_num_nodes_delegated;
  symbols.set_error_reporter(options, ProbeErrorReporter, &state);

  TfLiteTelemetryProfilerStruct profiler{};
  profiler.data = &state;
  profiler.ReportTelemetryEvent = ProbeReportTelemetryEvent;
  profiler.ReportTelemetryOpEvent = ProbeReportTelemetryOpEvent;
  profiler.ReportSettings = ProbeReportSettings;
  profiler.ReportBeginOpInvokeEvent = ProbeReportBeginOpInvokeEvent;
  profiler.ReportEndOpInvokeEvent = ProbeReportEndOpInvokeEvent;
  profiler.ReportOpInvokeEvent = ProbeReportOpInvokeEvent;
  symbols.set_telemetry_profiler(options, &profiler);

  // nullptr means TfLiteGpuDelegateOptionsV2Default(), matching the Java delegate configuration.
  TfLiteDelegate* delegate = symbols.gpu_delegate_create(nullptr);
  if (delegate == nullptr) {
    symbols.options_delete(options);
    symbols.model_delete(model);
    outcome.status = kStatusGpuDelegateCreateFailed;
    return outcome;
  }
  symbols.add_delegate(options, delegate);

  // Delegate preparation (and therefore the telemetry/reporter callbacks) runs synchronously here.
  TfLiteInterpreter* interpreter = symbols.interpreter_create(model, options);

  // The delegate and model must outlive the interpreter, so release in this order.
  if (interpreter != nullptr) symbols.interpreter_delete(interpreter);
  symbols.gpu_delegate_delete(delegate);
  symbols.options_delete(options);
  symbols.model_delete(model);

  if (interpreter == nullptr) {
    outcome.status = kStatusInterpreterCreateFailed;
    return outcome;
  }

  outcome.telemetry_seen = state.telemetry_seen;
  outcome.gpu_nodes = state.gpu_nodes;
  outcome.reporter_seen = state.reporter_seen;
  outcome.reporter_gpu = state.reporter_gpu;
  outcome.reporter_cpu = state.reporter_cpu;

  if (!state.telemetry_seen) {
    outcome.status = kStatusTelemetryMissing;
    return outcome;
  }
  if (state.gpu_nodes > kTotalOpCount) {
    outcome.status = kStatusInconsistentCounts;
    return outcome;
  }
  if (state.reporter_seen &&
      (state.reporter_gpu != state.gpu_nodes ||
       state.reporter_gpu + state.reporter_cpu != kTotalOpCount)) {
    outcome.status = kStatusInconsistentCounts;
    return outcome;
  }

  outcome.total_nodes = kTotalOpCount;
  outcome.status = state.reporter_seen ? kStatusTelemetryReporter : kStatusTelemetry;
  return outcome;
}

bool GetModelBuffer(JNIEnv* env, jobject buffer, const uint8_t** data, size_t* size) {
  if (env == nullptr || buffer == nullptr || data == nullptr || size == nullptr) return false;

  void* address = env->GetDirectBufferAddress(buffer);
  if (address == nullptr || env->ExceptionCheck()) return false;

  jclass buffer_class = env->GetObjectClass(buffer);
  if (buffer_class == nullptr) return false;
  jmethodID position_method = env->GetMethodID(buffer_class, "position", "()I");
  jmethodID remaining_method = env->GetMethodID(buffer_class, "remaining", "()I");
  env->DeleteLocalRef(buffer_class);
  if (position_method == nullptr || remaining_method == nullptr || env->ExceptionCheck()) {
    return false;
  }

  const jint offset = env->CallIntMethod(buffer, position_method);
  const jint length = env->CallIntMethod(buffer, remaining_method);
  if (env->ExceptionCheck() || offset < 0 || length <= 0) return false;

  *data = static_cast<const uint8_t*>(address) + offset;
  *size = static_cast<size_t>(length);
  return true;
}

jint ToJint(size_t value) {
  return value > static_cast<size_t>(INT32_MAX) ? INT32_MAX : static_cast<jint>(value);
}

}  // namespace

extern "C" JNIEXPORT jintArray JNICALL
Java_vn_tv1_restoration_GpuPartitionProbe_nativeProbe(JNIEnv* env, jclass,
                                                      jobject model_buffer) {
  ProbeOutcome outcome;
  const Symbols& symbols = GetSymbols();

  if (!symbols.loaded) {
    outcome.status = symbols.load_status;
  } else {
    const uint8_t* data = nullptr;
    size_t size = 0;
    if (!GetModelBuffer(env, model_buffer, &data, &size)) {
      outcome.status = kStatusBadModelBuffer;
    } else {
      outcome = RunProbe(symbols, data, size);
    }
  }

  const jint values[7] = {
      static_cast<jint>(outcome.status),
      ToJint(outcome.gpu_nodes),
      ToJint(outcome.total_nodes),
      ToJint(outcome.reporter_gpu),
      ToJint(outcome.reporter_cpu),
      outcome.telemetry_seen ? 1 : 0,
      outcome.reporter_seen ? 1 : 0,
  };

  jintArray result = env->NewIntArray(7);
  if (result == nullptr) return nullptr;
  env->SetIntArrayRegion(result, 0, 7, values);
  return result;
}
