/*
 * Minimal vendored declarations for the LiteRT telemetry C ABI.
 *
 * The LiteRT 1.4.2 AAR used by this module ships only the stable C API headers
 * (tflite/c/c_api.h, tflite/c/c_api_experimental.h, ...). The telemetry profiler and the GPU
 * delegate settings types are internal/experimental and are not included in the AAR, so they are
 * reproduced here from the LiteRT v1.4.1 sources:
 *
 *   tflite/profiling/telemetry/c/profiler.h
 *   tflite/profiling/telemetry/c/telemetry_setting.h
 *   tflite/profiling/telemetry/c/telemetry_setting_internal.h
 *
 * Copyright 2022 The TensorFlow Authors. All Rights Reserved.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 * ==============================================================================
 */

#ifndef TV1_RESTORATION_GPU_PARTITION_PROBE_TFLITE_TELEMETRY_VENDORED_H_
#define TV1_RESTORATION_GPU_PARTITION_PROBE_TFLITE_TELEMETRY_VENDORED_H_

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// See tflite/profiling/telemetry/c/telemetry_setting.h. `source` is a
// tflite::telemetry::TelemetrySource value; TFLITE_GPU is 3.
typedef struct TfLiteTelemetrySettings {
  uint32_t source;
  const void* data;
} TfLiteTelemetrySettings;

// See tflite/profiling/telemetry/c/telemetry_setting_internal.h. The ABI is confirmed against the
// AAR binaries: TfLiteTelemetryGpuDelegateSettingsGetNumNodesDelegated reads the first size_t
// (offset 0) and GetBackend reads the int at offset 8.
typedef struct TfLiteTelemetryGpuDelegateSettings {
  size_t num_nodes_delegated;
  int backend;  // enum Backend : int (UNKNOWN=0, OPENCL=1, OPENGL=2)
} TfLiteTelemetryGpuDelegateSettings;

// See tflite/profiling/telemetry/c/profiler.h. `void* data` is at offset 0 and the callbacks
// follow it in declaration order. This layout was verified against the AAR's
// libtensorflowlite_jni.so: the TfLiteTelemetryProfiler::ReportSettings bridge loads the callback
// from profiler + 0x18 and jumps to it with (profiler, setting_name, settings), i.e. `settings`
// carries the source in its own first field rather than as a separate argument.
typedef struct TfLiteTelemetryProfilerStruct TfLiteTelemetryProfilerStruct;
struct TfLiteTelemetryProfilerStruct {
  void* data;

  void (*ReportTelemetryEvent)(TfLiteTelemetryProfilerStruct* profiler,
                               const char* event_name, uint64_t status);
  void (*ReportTelemetryOpEvent)(TfLiteTelemetryProfilerStruct* profiler,
                                 const char* event_name, int64_t op_idx,
                                 int64_t subgraph_idx, uint64_t status);
  void (*ReportSettings)(TfLiteTelemetryProfilerStruct* profiler,
                         const char* setting_name,
                         const TfLiteTelemetrySettings* settings);

  uint32_t (*ReportBeginOpInvokeEvent)(TfLiteTelemetryProfilerStruct* profiler,
                                       const char* op_name, int64_t op_idx,
                                       int64_t subgraph_idx);
  void (*ReportEndOpInvokeEvent)(TfLiteTelemetryProfilerStruct* profiler,
                                 uint32_t event_handle);
  void (*ReportOpInvokeEvent)(TfLiteTelemetryProfilerStruct* profiler,
                              const char* op_name, uint64_t elapsed_time,
                              int64_t op_idx, int64_t subgraph_idx);
};

// tflite::telemetry::TelemetrySource::TFLITE_GPU.
#define TFLITE_TELEMETRY_SOURCE_GPU 3u

#ifdef __cplusplus
}  // extern "C"
#endif

#endif  // TV1_RESTORATION_GPU_PARTITION_PROBE_TFLITE_TELEMETRY_VENDORED_H_
