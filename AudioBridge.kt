package com.example.pulsestudio

object AudioBridge {
    init {
        System.loadLibrary("pulsestudio")
    }

    external fun nativeStart(): Boolean
    external fun nativeStop()
    external fun nativeSetPlaying(playing: Boolean)
    external fun nativeSetBpm(bpm: Float)
    external fun nativeSetStepNote(track: Int, scene: Int, step: Int, midiNote: Int, lengthSteps: Int)
    external fun nativeSetStepAutomation(track: Int, scene: Int, step: Int, cutoffNorm: Float, sendNorm: Float)
    external fun nativeQueueScene(track: Int, scene: Int)
    external fun nativeSetTrackVolume(track: Int, volume: Float)
    external fun nativeSetSidechainAmount(amount: Float)
    external fun nativeGetCurrentStep(): Int
    external fun nativeGetActiveScene(track: Int): Int
    external fun nativeGetQueuedScene(track: Int): Int
}
