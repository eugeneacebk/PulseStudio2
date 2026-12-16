#include "AudioEngine.h"
#include <algorithm>
#include <cstdlib>

AudioEngine::AudioEngine() {
    for (int t = 0; t < 4; ++t) {
        activeScene[t].store(0);
        queuedScene[t].store(-2);
        trackVolume[t].store(0.85f);
        for (int s = 0; s < 4; ++s) {
            for (int step = 0; step < 16; ++step) {
                patternNote[t][s][step].store(-1);
                patternLen[t][s][step].store(1);
                autoCutoff[t][s][step].store(0.75f);
                autoSend[t][s][step].store(t >= 2 ? 0.35f : 0.0f);
            }
        }
    }
    activeScene[3].store(-1);

    patternNote[0][0][0].store(36);
    patternNote[0][0][2].store(42);
    patternNote[0][0][4].store(36);
    patternNote[0][0][6].store(42);
    patternNote[0][0][8].store(36);
    patternNote[0][0][10].store(42);
    patternNote[0][0][12].store(36);
    patternNote[0][0][14].store(42);

    patternNote[1][0][0].store(41); patternLen[1][0][0].store(2);
    patternNote[1][0][3].store(41); patternLen[1][0][3].store(2);
    patternNote[1][0][6].store(44); patternLen[1][0][6].store(2);
    patternNote[1][0][8].store(46); patternLen[1][0][8].store(2);
    patternNote[1][0][11].store(44); patternLen[1][0][11].store(2);
    patternNote[1][0][14].store(48); patternLen[1][0][14].store(2);

    patternNote[2][0][0].store(65); patternLen[2][0][0].store(3);
    patternNote[2][0][4].store(68); patternLen[2][0][4].store(2);
    patternNote[2][0][6].store(72); patternLen[2][0][6].store(3);
    patternNote[2][0][10].store(70); patternLen[2][0][10].store(2);
    patternNote[2][0][12].store(68); patternLen[2][0][12].store(3);

    patternNote[3][0][0].store(60); patternLen[3][0][0].store(8);
    patternNote[3][0][8].store(65); patternLen[3][0][8].store(8);

    delayBufferL.resize(48000, 0.0f);
    delayBufferR.resize(48000, 0.0f);
}

AudioEngine::~AudioEngine() {
    stop();
}

bool AudioEngine::start() {
    oboe::AudioStreamBuilder builder;
    builder.setDirection(oboe::Direction::Output)
           ->setPerformanceMode(oboe::PerformanceMode::LowLatency)
           ->setSharingMode(oboe::SharingMode::Exclusive)
           ->setFormat(oboe::AudioFormat::Float)
           ->setChannelCount(oboe::ChannelCount::Stereo)
           ->setDataCallback(this);

    oboe::Result result = builder.openStream(stream);
    if (result != oboe::Result::OK) return false;

    sampleRate = stream->getSampleRate();
    size_t bufSize = static_cast<size_t>(sampleRate * 1.5);
    delayBufferL.assign(bufSize, 0.0f);
    delayBufferR.assign(bufSize, 0.0f);

    return stream->requestStart() == oboe::Result::OK;
}

void AudioEngine::stop() {
    if (stream) {
        stream->stop();
        stream->close();
        stream.reset();
    }
}

void AudioEngine::setPlaying(bool playing) {
    if (playing && !isPlaying.load()) {
        currentStep.store(0);
        stepSampleCounter = 0.0;
        applyQueuedScenes();
        triggerStep(0);
    } else if (!playing) {
        for (auto &v : voices) v.active = false;
    }
    isPlaying.store(playing);
}

void AudioEngine::setBpm(float newBpm) {
    bpm.store(std::clamp(newBpm, 60.0f, 200.0f));
}

void AudioEngine::setStepNote(int track, int scene, int step, int midiNote, int lengthSteps) {
    if (track >= 0 && track < 4 && scene >= 0 && scene < 4 && step >= 0 && step < 16) {
        patternNote[track][scene][step].store(midiNote);
        patternLen[track][scene][step].store(std::clamp(lengthSteps, 1, 16));
    }
}

void AudioEngine::setStepAutomation(int track, int scene, int step, float cutoffNorm, float sendNorm) {
    if (track >= 0 && track < 4 && scene >= 0 && scene < 4 && step >= 0 && step < 16) {
        autoCutoff[track][scene][step].store(std::clamp(cutoffNorm, 0.05f, 1.0f));
        autoSend[track][scene][step].store(std::clamp(sendNorm, 0.0f, 1.0f));
    }
}

void AudioEngine::queueScene(int track, int scene) {
    if (track < 0 || track >= 4 || scene < -1 || scene >= 4) return;
    if (!isPlaying.load()) {
        activeScene[track].store(scene);
        queuedScene[track].store(-2);
    } else {
        if (queuedScene[track].load() == scene) {
            queuedScene[track].store(-2);
        } else {
            queuedScene[track].store(scene);
        }
    }
}

void AudioEngine::setTrackVolume(int track, float volume) {
    if (track >= 0 && track < 4) {
        trackVolume[track].store(std::clamp(volume, 0.0f, 1.2f));
    }
}

void AudioEngine::setSidechainAmount(float amount) {
    sidechainAmount.store(std::clamp(amount, 0.0f, 1.0f));
}

void AudioEngine::applyQueuedScenes() {
    for (int t = 0; t < 4; ++t) {
        int q = queuedScene[t].exchange(-2);
        if (q != -2) {
            activeScene[t].store(q);
        }
    }
}

void AudioEngine::triggerStep(int step) {
    for (int t = 0; t < 4; ++t) {
        int s = activeScene[t].load();
        if (s >= 0 && s < 4) {
            int note = patternNote[t][s][step].load();
            if (note >= 0) {
                int len = patternLen[t][s][step].load();
                triggerVoice(t, note, len);
                if (t == 0 && note < 40) {
                    sidechainEnv = 1.0f;
                }
            }
        }
    }
}

void AudioEngine::triggerVoice(int track, int midiNote, int lengthSteps) {
    if (track == 1) {
        for (auto &v : voices) {
            if (v.active && v.trackIndex == 1) {
                v.active = false;
            }
        }
    }

    for (auto &v : voices) {
        if (!v.active) {
            v.active = true;
            v.trackIndex = track;
            v.midiNote = midiNote;
            v.phase = 0.0;
            v.phase2 = 0.25;
            v.frequency = 440.0 * std::pow(2.0, (midiNote - 69) / 12.0);
            v.env = 1.0f;
            v.filterState = 0.0f;

            double stepSec = 60.0 / bpm.load() / 4.0;
            double durationSec = (track == 0) ? 0.22 : (stepSec * lengthSteps * 0.95 + 0.08);
            v.totalSamples = std::max(1, static_cast<int>(sampleRate * durationSec));
            v.samplesRemaining = v.totalSamples;
            return;
        }
    }
}

float AudioEngine::renderVoice(Voice &v, float cutoffNorm) {
    if (!v.active) return 0.0f;

    float progress = 1.0f - (static_cast<float>(v.samplesRemaining) / v.totalSamples);
    float out = 0.0f;

    if (v.trackIndex == 0) {
        v.env = std::pow(1.0f - progress, 1.8f);
        if (v.midiNote < 40) {
            double freq = 46.0 + 145.0 * std::pow(1.0 - progress, 6.5);
            v.phase += freq / sampleRate;
            if (v.phase > 1.0) v.phase -= 1.0;
            out = std::sin(v.phase * 2.0 * M_PI) * v.env * 0.8f;
        } else {
            float noise = ((std::rand() % 2000) / 1000.0f) - 1.0f;
            float hatEnv = std::pow(1.0f - progress, 5.5f);
            out = noise * hatEnv * 0.28f;
        }
    } else if (v.trackIndex == 1) {
        float release = (progress > 0.85f) ? (1.0f - (progress - 0.85f) / 0.15f) : 1.0f;
        v.env = release;
        v.phase += v.frequency / sampleRate;
        if (v.phase > 1.0) v.phase -= 1.0;
        float saw = static_cast<float>(2.0 * v.phase - 1.0);
        float sub = std::sin(v.phase * 2.0 * M_PI);
        float raw = (saw * 0.55f + sub * 0.55f) * v.env * 0.5f;

        float alpha = std::clamp(cutoffNorm * cutoffNorm * 0.65f + 0.02f, 0.02f, 0.85f);
        v.filterState += alpha * (raw - v.filterState);
        out = v.filterState;
    } else if (v.trackIndex == 2) {
        float decay = std::pow(1.0f - progress, 1.3f);
        v.env = decay;
        v.phase += v.frequency / sampleRate;
        v.phase2 += (v.frequency * 1.006) / sampleRate;
        if (v.phase > 1.0) v.phase -= 1.0;
        if (v.phase2 > 1.0) v.phase2 -= 1.0;
        float osc1 = static_cast<float>(2.0 * v.phase - 1.0);
        float osc2 = static_cast<float>(2.0 * v.phase2 - 1.0);
        float raw = (osc1 + osc2) * 0.24f * v.env;

        float alpha = std::clamp(cutoffNorm * cutoffNorm * 0.8f + 0.03f, 0.03f, 0.92f);
        v.filterState += alpha * (raw - v.filterState);
        out = v.filterState;
    } else {
        float attack = std::min(1.0f, progress * 4.0f);
        float release = (progress > 0.75f) ? (1.0f - (progress - 0.75f) / 0.25f) : 1.0f;
        v.env = attack * release;
        v.phase += v.frequency / sampleRate;
        v.phase2 += (v.frequency * 0.995) / sampleRate;
        if (v.phase > 1.0) v.phase -= 1.0;
        if (v.phase2 > 1.0) v.phase2 -= 1.0;
        float tri = std::abs(4.0f * static_cast<float>(v.phase) - 2.0f) - 1.0f;
        float sin2 = std::sin(v.phase2 * 2.0 * M_PI);
        float raw = (tri * 0.5f + sin2 * 0.5f) * v.env * 0.34f;

        float alpha = std::clamp(cutoffNorm * cutoffNorm * 0.7f + 0.03f, 0.03f, 0.88f);
        v.filterState += alpha * (raw - v.filterState);
        out = v.filterState;
    }

    v.samplesRemaining--;
    if (v.samplesRemaining <= 0) {
        v.active = false;
    }
    return out;
}

oboe::DataCallbackResult AudioEngine::onAudioReady(
        oboe::AudioStream *oboeStream,
        void *audioData,
        int32_t numFrames) {
    auto *output = static_cast<float *>(audioData);
    double currentBpm = bpm.load();
    double samplesPer16th = (60.0 / currentBpm / 4.0) * sampleRate;

    size_t delayLen = delayBufferL.size();
    size_t delayOffsetL = static_cast<size_t>((60.0 / currentBpm) * 0.75 * sampleRate) % delayLen;
    size_t delayOffsetR = static_cast<size_t>((60.0 / currentBpm) * 0.50 * sampleRate) % delayLen;

    float scAmt = sidechainAmount.load();
    float scReleaseRate = static_cast<float>(1.0 / (sampleRate * 0.28));

    for (int i = 0; i < numFrames; ++i) {
        if (isPlaying.load()) {
            stepSampleCounter += 1.0;
            if (stepSampleCounter >= samplesPer16th) {
                stepSampleCounter -= samplesPer16th;
                int nextStep = (currentStep.load() + 1) % 16;
                currentStep.store(nextStep);

                if (nextStep == 0) {
                    applyQueuedScenes();
                }
                triggerStep(nextStep);
            }
        }

        if (sidechainEnv > 0.0f) {
            sidechainEnv = std::max(0.0f, sidechainEnv - scReleaseRate);
        }
        float duckGain = 1.0f - (sidechainEnv * scAmt * 0.85f);

        int stepIdx = currentStep.load();
        float trackMix[4] = {0.0f, 0.0f, 0.0f, 0.0f};
        float sendToFx = 0.0f;

        for (auto &v : voices) {
            if (v.active) {
                int t = v.trackIndex;
                int s = activeScene[t].load();
                float cutoff = (s >= 0 && s < 4) ? autoCutoff[t][s][stepIdx].load() : 0.75f;
                float sample = renderVoice(v, cutoff);
                trackMix[t] += sample;
            }
        }

        float drySum = 0.0f;
        for (int t = 0; t < 4; ++t) {
            float vol = trackVolume[t].load();
            float sig = trackMix[t] * vol;
            if (t > 0) {
                sig *= duckGain;
            }
            drySum += sig;

            int s = activeScene[t].load();
            float sendLvl = (s >= 0 && s < 4) ? autoSend[t][s][stepIdx].load() : 0.0f;
            sendToFx += sig * sendLvl;
        }

        size_t readL = (delayWritePos + delayLen - delayOffsetL) % delayLen;
        size_t readR = (delayWritePos + delayLen - delayOffsetR) % delayLen;
        float delL = delayBufferL[readL];
        float delR = delayBufferR[readR];

        delayBufferL[delayWritePos] = sendToFx * 0.5f + delR * 0.42f;
        delayBufferR[delayWritePos] = sendToFx * 0.5f + delL * 0.42f;
        delayWritePos = (delayWritePos + 1) % delayLen;

        output[i * 2] = std::tanh(drySum + delL * 0.55f);
        output[i * 2 + 1] = std::tanh(drySum + delR * 0.55f);
    }

    return oboe::DataCallbackResult::Continue;
}
