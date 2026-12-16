#include <jni.h>
#include "AudioEngine.h"

static AudioEngine *engine = nullptr;

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeStart(JNIEnv *, jobject) {
    if (!engine) {
        engine = new AudioEngine();
    }
    return engine->start() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeStop(JNIEnv *, jobject) {
    if (engine) {
        engine->stop();
        delete engine;
        engine = nullptr;
    }
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetPlaying(JNIEnv *, jobject, jboolean playing) {
    if (engine) engine->setPlaying(playing == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetBpm(JNIEnv *, jobject, jfloat bpm) {
    if (engine) engine->setBpm(bpm);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetStepNote(
        JNIEnv *, jobject, jint track, jint scene, jint step, jint midiNote, jint lengthSteps) {
    if (engine) engine->setStepNote(track, scene, step, midiNote, lengthSteps);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetStepAutomation(
        JNIEnv *, jobject, jint track, jint scene, jint step, jfloat cutoffNorm, jfloat sendNorm) {
    if (engine) engine->setStepAutomation(track, scene, step, cutoffNorm, sendNorm);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeQueueScene(
        JNIEnv *, jobject, jint track, jint scene) {
    if (engine) engine->queueScene(track, scene);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetTrackVolume(
        JNIEnv *, jobject, jint track, jfloat volume) {
    if (engine) engine->setTrackVolume(track, volume);
}

JNIEXPORT void JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeSetSidechainAmount(
        JNIEnv *, jobject, jfloat amount) {
    if (engine) engine->setSidechainAmount(amount);
}

JNIEXPORT jint JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeGetCurrentStep(JNIEnv *, jobject) {
    return engine ? engine->getCurrentStep() : 0;
}

JNIEXPORT jint JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeGetActiveScene(JNIEnv *, jobject, jint track) {
    return engine ? engine->getActiveScene(track) : -1;
}

JNIEXPORT jint JNICALL
Java_com_example_pulsestudio_AudioBridge_nativeGetQueuedScene(JNIEnv *, jobject, jint track) {
    return engine ? engine->getQueuedScene(track) : -2;
}

}
