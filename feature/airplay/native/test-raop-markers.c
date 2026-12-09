#include <assert.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include "raop_buffer.h"

enum packet { AUDIO, HEADER_ONLY, EMPTY_TAG, FOUR_BYTE_AUDIO };

static int put(raop_buffer_t *b, unsigned short seq, enum packet kind) {
    unsigned char data[17] = {0x80, 96, seq >> 8, (unsigned char)seq};
    unsigned int stamp = (unsigned int)seq * 480;
    data[4] = stamp >> 24; data[5] = stamp >> 16; data[6] = stamp >> 8; data[7] = stamp;
    if (kind == EMPTY_TAG) { data[13] = 0x68; data[14] = 0x34; }
    else if (kind != HEADER_ONLY) data[12] = 42;
    unsigned short len = kind == HEADER_ONLY ? 12 : kind == AUDIO ? 17 : 16;
    return raop_buffer_enqueue(b, data, len, 1);
}

static int take(raop_buffer_t *b, int no_resend, unsigned short expected_empty) {
    unsigned int size;
    uint32_t stamp;
    unsigned short seq, confirmed;
    unsigned char *payload = raop_buffer_dequeue(b, &size, &stamp, &seq, &confirmed, no_resend);
    if (!payload) return -1;
    assert((size == 4 || size == 5) && payload[0] == 42);
    assert(confirmed == expected_empty && stamp == (unsigned int)seq * 480);
    free(payload);
    return seq;
}

struct request { int first, count; };
static int remember_request(void *arg, unsigned short seq, unsigned short count) {
    struct request *request = arg;
    request->first = seq;
    request->count = count;
    return 0;
}
static void check_resend(raop_buffer_t *b, int seq, int count) {
    struct request request = {-1, 0};
    raop_buffer_handle_resends(b, remember_request, &request);
    assert(request.first == seq && request.count == count);
}

static void start(raop_buffer_t *b, unsigned short seq, bool mirror) {
    raop_buffer_flush(b, -1);
    raop_buffer_track_empty_slots(b, mirror);
    assert(put(b, seq - 5, EMPTY_TAG) == RAOP_IGNORED_NO_DATA);
    assert(put(b, seq, AUDIO) == 1 && take(b, 0, 0) == seq);
}

static void resume(raop_buffer_t *b, unsigned short control_rport) {
    bool no_resend = control_rport == 0;
    start(b, 100, true);
    assert(put(b, 101, HEADER_ONLY) == RAOP_QUEUED_NO_DATA && take(b, 0, 0) == -1);
    assert(put(b, 101, HEADER_ONLY) == RAOP_IGNORED_NO_DATA);
    assert(put(b, 102, EMPTY_TAG) == RAOP_QUEUED_NO_DATA && take(b, 0, 0) == -1);
    check_resend(b, -1, 0);
    assert(put(b, 103, FOUR_BYTE_AUDIO) == 1 && take(b, no_resend, 2) == 103);
    assert(take(b, no_resend, 0) == -1);
}

int main(void) {
    logger_t *logger = logger_init();
    unsigned char zeros[16] = {0};
    raop_buffer_t *b = raop_buffer_init(logger, zeros, zeros);
    assert(b);
    resume(b, 6000);
    resume(b, 0);

    // A marker beyond a real hole cannot release the later audio or suppress the resend.
    start(b, 500, true);
    assert(put(b, 502, EMPTY_TAG) == RAOP_QUEUED_NO_DATA);
    assert(put(b, 503, AUDIO) == 1 && take(b, 0, 0) == -1);
    assert(put(b, 1000, HEADER_ONLY) == RAOP_IGNORED_NO_DATA);
    check_resend(b, 501, 1);
    assert(put(b, 501, AUDIO) == 1 && take(b, 0, 0) == 501 && take(b, 0, 1) == 503);

    // The marker arrives last and immediately releases an already queued sound.
    start(b, 600, true);
    assert(put(b, 602, AUDIO) == 1 && take(b, 0, 0) == -1);
    check_resend(b, 601, 1);
    assert(put(b, 601, EMPTY_TAG) == RAOP_QUEUED_NO_DATA && take(b, 0, 1) == 602);
    check_resend(b, -1, 0);

    // A real retransmission wins over a placeholder that is still in the window.
    start(b, 700, true);
    assert(put(b, 702, EMPTY_TAG) == RAOP_QUEUED_NO_DATA);
    assert(put(b, 702, AUDIO) == 1 && put(b, 702, HEADER_ONLY) == RAOP_IGNORED_NO_DATA);
    assert(put(b, 701, AUDIO) == 1 && take(b, 0, 0) == 701 && take(b, 0, 0) == 702);

    start(b, 65534, true);
    for (int i = 1; i <= 400; ++i) {
        assert(put(b, (unsigned short)(65534+i), EMPTY_TAG) == RAOP_QUEUED_NO_DATA);
        assert(take(b, 0, 0) == -1);
    }
    assert(put(b, 399, AUDIO) == 1 && take(b, 0, 400) == 399);

    // FLUSH with an explicit next sequence preserves a known starting slot.
    start(b, 100, true);
    raop_buffer_flush(b, 800);
    assert(put(b, 800, HEADER_ONLY) == RAOP_QUEUED_NO_DATA && take(b, 0, 0) == -1);
    assert(put(b, 801, AUDIO) == 1 && take(b, 0, 1) == 801);
    raop_buffer_flush(b, -1);
    assert(put(b, 802, HEADER_ONLY) == RAOP_IGNORED_NO_DATA);
    assert(put(b, 900, AUDIO) == 1); // first media established an anchor before NTP can drain it
    assert(put(b, 901, EMPTY_TAG) == RAOP_QUEUED_NO_DATA && take(b, 0, 0) == 900);
    assert(put(b, 902, AUDIO) == 1 && take(b, 0, 1) == 902);

    start(b, 100, false);
    assert(put(b, 101, HEADER_ONLY) == RAOP_IGNORED_NO_DATA);
    assert(put(b, 102, EMPTY_TAG) == RAOP_IGNORED_NO_DATA);
    assert(put(b, 103, AUDIO) == 1 && take(b, 0, 0) == -1);
    check_resend(b, 101, 2);
    raop_buffer_destroy(b);
    logger_destroy(logger);
    puts("PASS: UxPlay confirmed no-data slots, both resend modes, true gap recovery, reorder, duplicates, wrap, and music");
}
