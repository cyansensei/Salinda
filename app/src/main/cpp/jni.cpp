#include <jni.h>
#include <mutex>
#include <string>
#include "gpu.h"
#include "rife.h"

static std::mutex lock;
static RIFE* rife = nullptr;

extern "C" JNIEXPORT jboolean JNICALL
Java_id_galeri_berurut_Rife_load(JNIEnv* env, jobject, jstring dir) {
    std::lock_guard<std::mutex> guard(lock);
    if (rife) return JNI_TRUE;
    ncnn::create_gpu_instance();
    if (ncnn::get_gpu_count() < 1) return JNI_FALSE;
    const char* chars = env->GetStringUTFChars(dir, nullptr);
    std::string path(chars);
    env->ReleaseStringUTFChars(dir, chars);
    // gpu 0, tanpa tta/uhd, 1 thread, model v4
    RIFE* r = new RIFE(0, false, false, false, 1, false, true);
    if (r->load(path) != 0) {
        delete r;
        return JNI_FALSE;
    }
    rife = r;
    return JNI_TRUE;
}

/** a, b, out: piksel RGB 3 byte, ukuran w x h, direct ByteBuffer. */
extern "C" JNIEXPORT jboolean JNICALL
Java_id_galeri_berurut_Rife_interpolate(JNIEnv* env, jobject, jobject a, jobject b, jint w, jint h, jfloat t, jobject out) {
    std::lock_guard<std::mutex> guard(lock);
    if (!rife) return JNI_FALSE;
    void* pa = env->GetDirectBufferAddress(a);
    void* pb = env->GetDirectBufferAddress(b);
    void* po = env->GetDirectBufferAddress(out);
    if (!pa || !pb || !po) return JNI_FALSE;
    ncnn::Mat in0(w, h, pa, (size_t)3, 3);
    ncnn::Mat in1(w, h, pb, (size_t)3, 3);
    ncnn::Mat result(w, h, po, (size_t)3, 3);
    return rife->process(in0, in1, t, result) == 0 ? JNI_TRUE : JNI_FALSE;
}
