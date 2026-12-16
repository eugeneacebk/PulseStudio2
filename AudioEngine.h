#pragma once

#include <oboe/Oboe.h>
#include <atomic>
#include <vector>
#include <cmath>
#include <array>

struct Voice {
    bool active = false;
    int trackIndex = 0;
    int midiNote = 60;
    double phase = 0.0;
    double phase2 = 0.0;
    double frequency = 440.0;
    float env = 0.0f;
    float filterState = 0.0f;
    int samplesRemaining = 0;
    int totalSamples = 1;
};

class AudioEngine : public oboe::AudioStreamDataCallback {
public:
    AudioEngine();
    ~AudioEngine();

    bool start();
    void stop();

    void setPlaying(bool playing);
    void setBpm(float bpm);
    void setStepNote(int track, int scene, int step, int midiNote, int lengthSteps);
    void setStepAutomation(int track, int scene, int step, float cutoffNorm, float sendNorm);
    void queueScene(int track, int scene);
    void setTrackVolume(int track, float volume);
    void setSidechainAmount(float amount);

    int getCurrentStep() const { return currentStep.load(); }
    int getActiveScene(int track) const {
        return (track >= 0 && track < 4) ? activeScene[track].load() : -1;
    }
    int getQueuedScene(int track) const {
        return (track >= 0 && track < 4) ? queuedScene[track].load() : -2;
    }

    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream *oboeStream,
            void *audioData,
            int32_t numFrames) override;

private:
    std::shared_ptr<oboe::AudioStream> stream;
    std::atomic<bool> isPlaying{false};
    std::atomic<float> bpm{124.0f};
    std::atomic<int> currentStep{0};

    std::atomic<int> patternNote[4][4][16];
    std::atomic<int> patternLen[4][4][16];
    std::atomic<float> autoCutoff[4][4][16];
    std::atomic<float> autoSend[4][4][16];

    std::atomic<int> activeScene[4];
    std::atomic<int> queuedScene[4];

    std::atomic<float> trackVolume[4];
    std::atomic<float> sidechainAmount{0.45f};
    float sidechainEnv = 0.0f;

    double sampleRate = 48000.0;
    double stepSampleCounter = 0.0;

    static constexpr int MAX_VOICES = 32;
    std::array<Voice, MAX_VOICES> voices;

    std::vector<float> delayBufferL;
    std::vector<float> delayBufferR;
    size_t delayWritePos = 0;

    void applyQueuedScenes();
    void triggerStep(int step);
    void triggerVoice(int track, int midiNote, int lengthSteps);
    float renderVoice(Voice &v, float cutoffNorm);
};
