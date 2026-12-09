#include "rtp_sequence.h"
#include <cassert>
#include <iostream>

int main() {
    RtpSequence stream;
    for (uint16_t sequence : {65534, 65535, 0, 1, 1, 0, 3}) stream.delivered(sequence);
    assert(stream.packets == 7 && stream.missing == 1 && stream.resets == 0);
    stream.delivered(6, 2); // explicitly received no-data slots 4 and 5
    stream.delivered(10, 2); // one unknown gap and two confirmed slots
    assert(stream.packets == 9 && stream.missing == 2 && stream.resets == 0);
    stream.flush();
    stream.delivered(57000);
    stream.delivered(57002);
    stream.delivered(12000);
    stream.delivered(12001);
    assert(stream.packets == 13 && stream.missing == 3 && stream.resets == 2);
    stream = {};
    stream.delivered(4000);
    assert(stream.packets == 1 && stream.missing == 0 && stream.resets == 0);
    std::cout << "PASS: post-reorder delivery counts wrap, gaps, duplicates, FLUSH and SETUP\n";
}
