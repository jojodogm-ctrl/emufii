// Pins a thread of this process to a CPU mask: the Thor's scheduler ran the RenderThread on its little cores.
#define _GNU_SOURCE
#include <jni.h>
#include <sched.h>
#include <stdint.h>

JNIEXPORT jboolean JNICALL
Java_eu_emufii_app_ui_FrameBoost_pin(JNIEnv *env, jobject self, jint tid, jlong mask) {
    (void) env;
    (void) self;
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int cpu = 0; cpu < 64; cpu++) {
        if ((uint64_t)mask & (UINT64_C(1) << cpu)) CPU_SET(cpu, &set);
    }
    return sched_setaffinity(tid, sizeof(set), &set) == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_eu_emufii_app_ui_FrameBoost_affinity(JNIEnv *env, jobject self) {
    (void) env;
    (void) self;
    cpu_set_t set;
    if (sched_getaffinity(0, sizeof(set), &set) != 0) return 0;
    uint64_t mask = 0;
    for (int cpu = 0; cpu < CPU_SETSIZE; ++cpu) {
        if (!CPU_ISSET(cpu, &set)) continue;
        if (cpu >= 64) return 0;
        mask |= UINT64_C(1) << cpu;
    }
    return (jlong)mask;
}
