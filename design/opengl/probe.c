#include <EGL/egl.h>
#include <GLES2/gl2.h>
#include <errno.h>
#include <math.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

// An isolated Android GLES2 probe. Run in the directory containing the two shaders.
static const char *vertex =
    "attribute vec2 position; varying mediump vec2 uv;"
    "void main(){uv=position*0.5+0.5;gl_Position=vec4(position,0.,1.);}";
static const GLfloat triangle[] = {-1, -1, 3, -1, -1, 3};
static const int64_t interval = 1000000000LL / 30;
static int width = 1920;
static int height = 1080;
static unsigned draws;
static FILE *samples;

static void require(int valid, const char *message) {
    if (!valid) {
        fprintf(stderr, "%s (EGL 0x%x, GL 0x%x, errno %d)\n",
                message, eglGetError(), glGetError(), errno);
        exit(2);
    }
}

static int64_t now(void) {
    struct timespec ts;
    require(clock_gettime(CLOCK_MONOTONIC, &ts) == 0, "clock_gettime");
    return ts.tv_sec * 1000000000LL + ts.tv_nsec;
}

static void wait_until(int64_t target) {
    struct timespec ts = {target / 1000000000LL, target % 1000000000LL};
    int result;
    do result = clock_nanosleep(CLOCK_MONOTONIC, TIMER_ABSTIME, &ts, NULL);
    while (result == EINTR);
    require(result == 0, "clock_nanosleep");
}

static GLuint shader(GLenum type, const char *source) {
    GLuint id = glCreateShader(type);
    glShaderSource(id, 1, &source, NULL);
    glCompileShader(id);
    GLint ok;
    glGetShaderiv(id, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char reason[2048];
        glGetShaderInfoLog(id, sizeof(reason), NULL, reason);
        fprintf(stderr, "%s\n", reason);
        require(0, "glCompileShader");
    }
    return id;
}

static GLuint pipeline(const char *filename) {
    char source[16384];
    FILE *file = fopen(filename, "rb");
    require(file != NULL, filename);
    size_t length = fread(source, 1, sizeof(source) - 1, file);
    require(!ferror(file) && feof(file), "read complete fragment source");
    source[length] = 0;
    fclose(file);
    GLuint vert = shader(GL_VERTEX_SHADER, vertex);
    GLuint frag = shader(GL_FRAGMENT_SHADER, source);
    GLuint program = glCreateProgram();
    glAttachShader(program, vert);
    glAttachShader(program, frag);
    glBindAttribLocation(program, 0, "position");
    glLinkProgram(program);
    GLint ok;
    glGetProgramiv(program, GL_LINK_STATUS, &ok);
    require(ok, "glLinkProgram");
    glDeleteShader(vert);
    glDeleteShader(frag);
    return program;
}

enum scene { WAITING, PLAYBACK };

static void frame(enum scene scene, GLint phase, double cycle_fraction) {
    if (scene == PLAYBACK) return;
    double angle = 6.283185307179586 * cycle_fraction;
    glUniform2f(phase, (float)cos(angle), (float)sin(angle));
    glDrawArrays(GL_TRIANGLES, 0, 3);
    ++draws;
}

// Hash the entire attachment to catch blank, inert or discontinuous animations.
// Readbacks and shader compilation are excluded from the timed loop.
static uint32_t checksum(void) {
    size_t bytes = (size_t)width * height * 4;
    unsigned char *pixels = malloc(bytes);
    require(pixels != NULL, "allocating readback");
    glReadPixels(0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    uint32_t hash = 2166136261u;
    for (size_t i = 0; i < bytes; i++) hash = (hash ^ pixels[i]) * 16777619u;
    free(pixels);
    return hash;
}

static int ascending(const void *a, const void *b) {
    int64_t x = *(const int64_t *)a, y = *(const int64_t *)b;
    return (x > y) - (x < y);
}

static int measure(const char *name, int seconds) {
    GLuint program = pipeline(name);
    glUseProgram(program);
    glUniform1f(glGetUniformLocation(program, "aspect"), (float)width / height);
    GLint phase = glGetUniformLocation(program, "phase");
    require(phase >= 0, "phase uniform");
    frame(WAITING, phase, 0.0);
    uint32_t start_hash = checksum();
    frame(WAITING, phase, 0.5);
    uint32_t middle_hash = checksum();
    frame(WAITING, phase, 1.0);
    uint32_t end_hash = checksum();
    printf("%s start=%08x peak=%08x end=%08x\n", name, start_hash, middle_hash, end_hash);
    require(start_hash == end_hash && middle_hash != start_hash, "phase readbacks");
    for (int i = 0; i < 20; i++) {
        frame(WAITING, phase, i / 20.0);
        glFinish();
    }
    int slots = seconds * 30, count = 0, missed = 0;
    int64_t times[480];
    require(slots <= (int)(sizeof(times) / sizeof(times[0])), "sample capacity");
    int64_t start = now();
    for (int slot = 0; slot < slots; slot++) {
        int64_t target = start + slot * interval;
        wait_until(target);
        int64_t before = now();
        if (before >= target + interval) {
            fprintf(samples, "%s,%d,skipped,%lld,\n", name, slot, (long long)(before - target));
            continue;
        }
        frame(WAITING, phase, (double)slot / slots);
        glFinish();
        int64_t after = now();
        times[count++] = after - before;
        missed += after > target + interval;
        fprintf(samples, "%s,%d,draw,%lld,%lld\n", name, slot, (long long)(before - target),
                (long long)(after - before));
    }
    wait_until(start + slots * interval);
    double duration = (now() - start) * 1e-9;
    require(count > 0, "no frames");
    qsort(times, count, sizeof(times[0]), ascending);
    printf("%s slots=%d frames=%d skipped=%d deadline_misses=%d fps=%.3f "
           "median_ms=%.3f p95_ms=%.3f max_ms=%.3f\n", name, slots, count, slots-count, missed,
           count / duration, times[(count - 1) / 2] * 1e-6, times[(count*95+99)/100-1] * 1e-6,
           times[count-1] * 1e-6);
    unsigned before_playback = draws;
    // Keep delivering synthetic frame opportunities to check the mode guard.
    start = now();
    for (int i = 1; i <= 60; i++) {
        wait_until(start + i * interval);
        frame(PLAYBACK, phase, (double)i / 60);
    }
    unsigned playback_draws = draws - before_playback;
    frame(WAITING, phase, 0.0);
    glFinish();
    printf("%s playback_ticks=60 playback_draws=%u resume_draws=%u\n", name, playback_draws,
           draws - before_playback - playback_draws);
    require(playback_draws == 0 && draws == before_playback + 1, "scene switch");
    require(glGetError() == GL_NO_ERROR, "GL rendering");
    glDeleteProgram(program);
    return count == slots && missed == 0;
}

int main(int argc, char **argv) {
    if (argc == 3) {
        width = atoi(argv[1]);
        height = atoi(argv[2]);
    }
    require(width > 0 && width <= 1920 && height > 0 && height <= 1200, "surface dimensions");
    EGLDisplay display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    require(eglInitialize(display, NULL, NULL), "eglInitialize");
    const EGLint config_args[] = { EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE,
        EGL_OPENGL_ES2_BIT, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 8, EGL_NONE };
    EGLConfig config;
    EGLint count;
    require(eglChooseConfig(display, config_args, &config, 1, &count) && count == 1, "eglChooseConfig");
    const EGLint surface_args[] = { EGL_WIDTH, width, EGL_HEIGHT, height, EGL_NONE };
    const EGLint context_args[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
    EGLSurface surface = eglCreatePbufferSurface(display, config, surface_args);
    EGLContext context = eglCreateContext(display, config, EGL_NO_CONTEXT, context_args);
    require(eglMakeCurrent(display, surface, surface, context), "eglMakeCurrent");
    printf("surface=EGL_PBUFFER size=%dx%d renderer=%s version=%s\n",
           width, height, glGetString(GL_RENDERER), glGetString(GL_VERSION));
    glViewport(0, 0, width, height);
    glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 0, triangle);
    glEnableVertexAttribArray(0);
    samples = fopen("frames.csv", "w");
    require(samples != NULL, "creating frames.csv");
    fprintf(samples, "effect,slot,event,wake_delay_ns,draw_and_finish_ns\n");
    int satin = measure("satin.frag", 16);
    int mercury = measure("mercury.frag", 12);
    require(fclose(samples) == 0, "saving samples");
    eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    eglDestroyContext(display, context);
    eglDestroySurface(display, surface);
    eglTerminate(display);
    return satin && mercury ? 0 : 3;
}
