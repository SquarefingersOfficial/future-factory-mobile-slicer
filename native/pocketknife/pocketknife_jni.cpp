// JNI bridge for Android: de.crysxd.pocketknife.engine.NativeEngine
#include "pocketknife.h"

#include <jni.h>
#include <string>

namespace {

struct CallbackContext {
    JavaVM* vm;
    jobject listener; // global ref
    jmethodID method;
};

// Called from libslic3r worker threads -> attach if needed.
void on_progress(int percent, const char* message, void* user)
{
    auto* ctx = static_cast<CallbackContext*>(user);
    if (ctx->listener == nullptr || ctx->method == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (ctx->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (ctx->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring msg = env->NewStringUTF(message != nullptr ? message : "");
    env->CallVoidMethod(ctx->listener, ctx->method, static_cast<jint>(percent), msg);
    env->DeleteLocalRef(msg);
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) ctx->vm->DetachCurrentThread();
}

// pk_set_log_callback listener: global ref + method, replaced on every install. Called from the engine's log worker thread.
CallbackContext g_log_ctx{nullptr, nullptr, nullptr};

void on_log(int level, const char* message, void* user)
{
    auto* ctx = static_cast<CallbackContext*>(user);
    if (ctx->listener == nullptr || ctx->method == nullptr) return;
    JNIEnv* env = nullptr;
    bool attached = false;
    if (ctx->vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
        if (ctx->vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
        attached = true;
    }
    jstring msg = env->NewStringUTF(message != nullptr ? message : "");
    if (msg != nullptr) {
        env->CallVoidMethod(ctx->listener, ctx->method, static_cast<jint>(level), msg);
        env->DeleteLocalRef(msg);
    }
    if (env->ExceptionCheck()) env->ExceptionClear();
    if (attached) ctx->vm->DetachCurrentThread();
}

std::string to_string(JNIEnv* env, jstring value)
{
    if (value == nullptr) return {};
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars);
    env->ReleaseStringUTFChars(value, chars);
    return result;
}

const char* or_null(const std::string& s) { return s.empty() ? nullptr : s.c_str(); }

} // namespace

// Shared by nativeSlice / nativeSlicePlate: runs [slice] with a progress listener and builds NativeEngine.Result(code, error, printTimeS, filamentG, filamentMm).
template <class Fn>
static jobject run_slice(JNIEnv* env, jobject listener, Fn&& slice)
{
    CallbackContext ctx{nullptr, nullptr, nullptr};
    env->GetJavaVM(&ctx.vm);
    if (listener != nullptr) {
        ctx.listener = env->NewGlobalRef(listener);
        jclass cls = env->GetObjectClass(listener);
        ctx.method = env->GetMethodID(cls, "onProgress", "(ILjava/lang/String;)V");
        env->DeleteLocalRef(cls);
    }

    pk_result result{0, 0, 0};
    char error[1024] = {0};
    const int rc = slice(&on_progress, &ctx, &result, error, sizeof(error));
    if (ctx.listener != nullptr) env->DeleteGlobalRef(ctx.listener);

    jclass resultClass = env->FindClass("de/crysxd/pocketknife/engine/NativeEngine$Result");
    jmethodID ctor = env->GetMethodID(resultClass, "<init>", "(ILjava/lang/String;DDD)V");
    jstring message = rc == PK_OK ? nullptr : env->NewStringUTF(error[0] != '\0' ? error : "slice failed");
    return env->NewObject(resultClass, ctor, static_cast<jint>(rc), message, result.print_time_s, result.filament_g, result.filament_mm);
}

// Returns NativeEngine.Result(code, error, printTimeS, filamentG, filamentMm)
extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeSlice(JNIEnv* env,
                                                           jclass,
                                                           jstring work_dir,
                                                           jstring model_path,
                                                           jstring config_path,
                                                           jstring overrides,
                                                           jstring out_path,
                                                           jobject listener)
{
    const std::string work = to_string(env, work_dir);
    const std::string model = to_string(env, model_path);
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const std::string out = to_string(env, out_path);
    return run_slice(env, listener, [&](pk_progress_cb cb, void* user, pk_result* result, char* error, size_t error_len) {
        return pk_slice(work.c_str(), or_null(model), or_null(config), or_null(over), out.c_str(), cb, user, result, error, error_len);
    });
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeSlicePlate(JNIEnv* env,
                                                                jclass,
                                                                jstring work_dir,
                                                                jstring plate_path,
                                                                jstring config_path,
                                                                jstring overrides,
                                                                jstring out_path,
                                                                jobject listener)
{
    const std::string work = to_string(env, work_dir);
    const std::string plate = to_string(env, plate_path);
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const std::string out = to_string(env, out_path);
    return run_slice(env, listener, [&](pk_progress_cb cb, void* user, pk_result* result, char* error, size_t error_len) {
        return pk_slice_plate(work.c_str(), plate.c_str(), or_null(config), or_null(over), out.c_str(), cb, user, result, error, error_len);
    });
}

// Returns null on success, otherwise the error message.
static jstring error_or_null(JNIEnv* env, int rc, const char* error)
{
    if (rc == PK_OK) return nullptr;
    return env->NewStringUTF(error[0] != '\0' ? error : "3MF failed");
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeLoad3mf(JNIEnv* env, jclass, jstring work_dir, jstring path,
                                                             jstring out_dir, jstring manifest_path)
{
    char error[1024] = {0};
    const int rc = pk_load_3mf(to_string(env, work_dir).c_str(), to_string(env, path).c_str(),
                               to_string(env, out_dir).c_str(), to_string(env, manifest_path).c_str(), error, sizeof(error));
    return error_or_null(env, rc, error);
}

// ---- Painting (pk_paint_*): every call returns PaintCall(code, error, bytes, hit, handle) ------------------------------------------------

static jobject paint_call(JNIEnv* env, int rc, const char* error, pk_buffer* buffer, bool hit = false, jlong handle = 0, double distance = 0)
{
    jclass cls = env->FindClass("de/crysxd/pocketknife/engine/PaintCall");
    jmethodID ctor = env->GetMethodID(cls, "<init>", "(ILjava/lang/String;[BZJD)V");
    jstring message = rc == PK_OK ? nullptr : env->NewStringUTF(error[0] != '\0' ? error : "paint failed");
    jbyteArray bytes = nullptr;
    if (buffer != nullptr && buffer->data != nullptr && buffer->size > 0) {
        bytes = env->NewByteArray(static_cast<jsize>(buffer->size));
        env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(buffer->size), reinterpret_cast<const jbyte*>(buffer->data));
    }
    if (buffer != nullptr) pk_buffer_free(buffer);
    jobject result = env->NewObject(cls, ctor, static_cast<jint>(rc), message, bytes, static_cast<jboolean>(hit), handle, distance);
    env->DeleteLocalRef(cls);
    return result;
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintOpen(JNIEnv* env, jclass, jstring spec)
{
    char error[1024] = {0};
    long long handle = 0;
    pk_buffer info{nullptr, 0};
    const int rc = pk_paint_open(to_string(env, spec).c_str(), &handle, &info, error, sizeof(error));
    return paint_call(env, rc, error, &info, false, static_cast<jlong>(handle));
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintStep(JNIEnv* env, jclass, jlong handle, jstring step)
{
    char error[1024] = {0};
    int hit = 0;
    double distance = 0;
    pk_buffer render{nullptr, 0};
    const int rc = pk_paint_step(handle, to_string(env, step).c_str(), &hit, &distance, &render, error, sizeof(error));
    return paint_call(env, rc, error, &render, hit != 0, 0, distance);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintGet(JNIEnv* env, jclass, jlong handle, jint mesh, jint mode)
{
    char error[1024] = {0};
    pk_buffer paint{nullptr, 0};
    const int rc = pk_paint_get(handle, mesh, mode, &paint, error, sizeof(error));
    return paint_call(env, rc, error, &paint);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintSet(JNIEnv* env, jclass, jlong handle, jint mesh, jint mode, jbyteArray paint)
{
    char error[1024] = {0};
    pk_buffer render{nullptr, 0};
    const jsize size = paint != nullptr ? env->GetArrayLength(paint) : 0;
    jbyte* bytes = size > 0 ? env->GetByteArrayElements(paint, nullptr) : nullptr;
    const int rc = pk_paint_set(handle, mesh, mode, reinterpret_cast<const unsigned char*>(bytes), static_cast<size_t>(size), &render, error, sizeof(error));
    if (bytes != nullptr) env->ReleaseByteArrayElements(paint, bytes, JNI_ABORT);
    return paint_call(env, rc, error, &render);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintClear(JNIEnv* env, jclass, jlong handle, jint mode)
{
    char error[1024] = {0};
    pk_buffer render{nullptr, 0};
    const int rc = pk_paint_clear(handle, mode, &render, error, sizeof(error));
    return paint_call(env, rc, error, &render);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintRender(JNIEnv* env, jclass, jlong handle)
{
    char error[1024] = {0};
    pk_buffer render{nullptr, 0};
    const int rc = pk_paint_render(handle, &render, error, sizeof(error));
    return paint_call(env, rc, error, &render);
}

extern "C" JNIEXPORT void JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintClose(JNIEnv*, jclass, jlong handle)
{
    pk_paint_close(handle);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintPreview(JNIEnv* env, jclass, jstring mesh, jboolean part, jstring support, jstring seam, jstring color)
{
    char error[1024] = {0};
    pk_buffer render{nullptr, 0};
    const std::string mesh_path = to_string(env, mesh);
    const std::string support_path = to_string(env, support);
    const std::string seam_path = to_string(env, seam);
    const std::string color_path = to_string(env, color);
    const int rc = pk_paint_preview(mesh_path.c_str(), part ? 1 : 0, or_null(support_path), or_null(seam_path), or_null(color_path), &render, error, sizeof(error));
    return paint_call(env, rc, error, &render);
}

extern "C" JNIEXPORT jobject JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativePaintRemap(JNIEnv* env, jclass, jstring spec)
{
    char error[1024] = {0};
    pk_buffer result{nullptr, 0};
    const int rc = pk_paint_remap(to_string(env, spec).c_str(), &result, error, sizeof(error));
    return paint_call(env, rc, error, &result);
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeExport3mfPlate(JNIEnv* env, jclass, jstring work_dir,
                                                                    jstring plate_path, jstring config_path,
                                                                    jstring overrides, jstring out_path)
{
    char error[1024] = {0};
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const int rc = pk_export_3mf_plate(to_string(env, work_dir).c_str(), to_string(env, plate_path).c_str(),
                                       or_null(config), or_null(over), to_string(env, out_path).c_str(), error, sizeof(error));
    return error_or_null(env, rc, error);
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeExportGcode3mf(JNIEnv* env, jclass, jstring work_dir,
                                                                    jstring plate_path, jstring config_path,
                                                                    jstring overrides, jstring gcode_path,
                                                                    jstring thumbnail_path, jstring printer_model_id,
                                                                    jint prediction_seconds, jdouble weight_grams,
                                                                    jdouble filament_mm, jstring out_path)
{
    char error[1024] = {0};
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const std::string thumbnail = to_string(env, thumbnail_path);
    const int rc = pk_export_gcode_3mf(to_string(env, work_dir).c_str(), to_string(env, plate_path).c_str(),
                                       or_null(config), or_null(over), to_string(env, gcode_path).c_str(),
                                       or_null(thumbnail), to_string(env, printer_model_id).c_str(), prediction_seconds,
                                       weight_grams, filament_mm, to_string(env, out_path).c_str(), error, sizeof(error));
    return error_or_null(env, rc, error);
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeArrange(JNIEnv* env, jclass, jstring request_path, jstring result_path)
{
    char error[1024] = {0};
    const int rc = pk_arrange(to_string(env, request_path).c_str(), to_string(env, result_path).c_str(), error, sizeof(error));
    if (rc == PK_OK) return nullptr;
    return env->NewStringUTF(error[0] != '\0' ? error : "arrange failed");
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeWipeTower(JNIEnv* env, jclass, jstring work_dir, jstring plate_path,
                                                               jstring config_path, jstring overrides, jstring result_path)
{
    char error[1024] = {0};
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const int rc = pk_wipe_tower(to_string(env, work_dir).c_str(), to_string(env, plate_path).c_str(), or_null(config), or_null(over),
                                 to_string(env, result_path).c_str(), error, sizeof(error));
    if (rc == PK_OK) return nullptr;
    return env->NewStringUTF(error[0] != '\0' ? error : "prime tower estimate failed");
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeFlushMatrix(JNIEnv* env, jclass, jstring work_dir, jstring config_path,
                                                                 jstring overrides, jstring result_path)
{
    char error[1024] = {0};
    const std::string config = to_string(env, config_path);
    const std::string over = to_string(env, overrides);
    const int rc = pk_flush_matrix(to_string(env, work_dir).c_str(), or_null(config), or_null(over), to_string(env, result_path).c_str(),
                                   error, sizeof(error));
    if (rc == PK_OK) return nullptr;
    return env->NewStringUTF(error[0] != '\0' ? error : "flush matrix failed");
}

extern "C" JNIEXPORT void JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeCancel(JNIEnv*, jclass)
{
    pk_cancel();
}

extern "C" JNIEXPORT jstring JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeVersion(JNIEnv* env, jclass)
{
    return env->NewStringUTF(pk_version());
}

extern "C" JNIEXPORT void JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeDebugCrash(JNIEnv*, jclass)
{
    pk_debug_crash();
}

extern "C" JNIEXPORT void JNICALL
Java_de_crysxd_pocketknife_engine_NativeEngine_nativeSetLogListener(JNIEnv* env, jclass, jobject listener)
{
    // Stops the old worker first (drains its queue), so the old global ref is no longer in use afterwards.
    pk_set_log_callback(nullptr, nullptr);
    if (g_log_ctx.listener != nullptr) env->DeleteGlobalRef(g_log_ctx.listener);
    g_log_ctx = CallbackContext{nullptr, nullptr, nullptr};
    if (listener == nullptr) return;
    env->GetJavaVM(&g_log_ctx.vm);
    g_log_ctx.listener = env->NewGlobalRef(listener);
    jclass cls = env->GetObjectClass(listener);
    g_log_ctx.method = env->GetMethodID(cls, "onLog", "(ILjava/lang/String;)V");
    env->DeleteLocalRef(cls);
    pk_set_log_callback(&on_log, &g_log_ctx);
}
