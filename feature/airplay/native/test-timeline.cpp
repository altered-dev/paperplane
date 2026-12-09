#include "timeline_buffer.h"
#include <array>
#include <cassert>
#include <iostream>

static void checkRollingStream(int64_t gapNs) {
    // 10 samples = 10 ms. Leave the second old packet buffered at TEARDOWN.
    TimelineBuffer timeline(1000, 1, 10, 95);
    std::array<int16_t, 10> pcm, heard;
    pcm.fill(11);
    const auto start = 2 * NS_PER_SEC;
    timeline.write(pcm.data(), pcm.size(), start);
    timeline.read(heard.data(), heard.size());
    assert(heard == pcm);
    timeline.write(pcm.data(), pcm.size(), start + 10'000'000);

    timeline.flushAndReprime(); // SETUP, before any new packets or output callback
    const auto next = start + 20'000'000 + gapNs;
    for (size_t i = 0; i < pcm.size(); ++i) pcm[i] = 100 + i;
    timeline.write(pcm.data(), pcm.size(), next);
    auto second = pcm;
    for (auto &sample : second) sample += 100;
    timeline.write(second.data(), second.size(), next + 10'000'000);
    timeline.read(heard.data(), heard.size());
    assert(heard == pcm);
    timeline.read(heard.data(), heard.size());
    assert(heard == second);
    const auto debug = timeline.debugInfo();
    assert(debug.backlogMs == 0 && debug.metrics.drops == 0 && debug.metrics.silences == 0);
}

static void checkMirrorOnset() {
    auto probe = std::make_shared<MirrorOnset>();
    TimelineBuffer timeline(1000, 1, 10, 95, probe);
    std::array<int16_t, 10> pcm{}, out{};
    const auto start = monoNs() - 10'000'000;
    probe->begin(start);
    probe->encoded();
    const auto encoded = probe->snapshot().encodedMs;
    assert(encoded >= 10);
    timeline.observeOutput(out.data(), out.size(), timeline.read(out.data(), out.size()));
    timeline.write(pcm.data(), pcm.size(), 0);
    timeline.observeOutput(out.data(), out.size(), timeline.read(out.data(), out.size()));
    assert(probe->snapshot().decodedMs == -1 && probe->snapshot().outputMs == -1);

    pcm.back() = -1;
    timeline.write(pcm.data(), pcm.size(), 0);
    const auto callbackNs = timeline.read(out.data(), out.size());
    assert(out == pcm && probe->snapshot().decodedMs >= encoded);
    out.fill(0); // post-gain mute
    timeline.observeOutput(out.data(), out.size(), callbackNs);
    assert(probe->snapshot().outputMs == -1);
    timeline.write(pcm.data(), pcm.size(), 0);
    const auto unmutedNs = timeline.read(out.data(), out.size());
    timeline.observeOutput(out.data(), out.size(), unmutedNs);
    assert(probe->snapshot().outputMs == (unmutedNs - start) / 1'000'000);
    timeline.observeOutput(out.data(), out.size(), unmutedNs + 50'000'000);
    assert(probe->snapshot().outputMs == (unmutedNs - start) / 1'000'000);

    const auto next = monoNs();
    probe->begin(next);
    timeline.observeOutput(out.data(), out.size(), next - 1); // prior callback
    assert(probe->snapshot().encodedMs == -1 && probe->snapshot().decodedMs == -1 && probe->snapshot().outputMs == -1);
    probe->disable();
    probe->encoded();
    timeline.write(pcm.data(), pcm.size(), 0);
    timeline.observeOutput(pcm.data(), pcm.size(), next);
    assert(probe->snapshot().encodedMs == -1 && probe->snapshot().decodedMs == -1 && probe->snapshot().outputMs == -1);
}

int main() {
    checkMirrorOnset();
    std::cout << "PASS: encoded, decoded and post-gain callback onset; silence, mute and SETUP reset\n";
    checkRollingStream(300'000'000);
    checkRollingStream(-300'000'000);
    std::cout << "PASS: +300/-300 ms PTS discontinuities preserve all new PCM and discard the old tail\n";
}
