#!/usr/bin/env python3
"""Synthesises the Star Forge sounds (mono, so Minecraft can place and attenuate them in 3D).

Run from the project root:  python3 tools/gen_sounds.py
Needs: numpy, scipy and ffmpeg (libvorbis) on the PATH.
Loops (hum, rift ambience) are built in the frequency domain with whole numbers of cycles, so they repeat seamlessly.
"""
import os
import subprocess
import tempfile
import numpy as np
from scipy import signal
from scipy.io import wavfile

SR = 44100
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "starforge", "sounds")
rng = np.random.default_rng(424242)


# ------------------------------------------------------------------ building blocks
def T(d):
    return np.arange(int(d * SR)) / SR


def white(d):
    return rng.standard_normal(int(d * SR))


def lp(x, fc, order=4):
    return signal.sosfilt(signal.butter(order, min(fc, SR * 0.49), "low", fs=SR, output="sos"), x)


def clp(x, fc, order=4):
    """Circular (zero-phase, FFT) low-pass: unlike lp() it does not disturb the start, so loops stay seamless."""
    n = len(x)
    f = np.fft.rfftfreq(n, 1 / SR)
    return np.fft.irfft(np.fft.rfft(x) / np.sqrt(1 + (f / fc) ** (2 * order)), n)


def hp(x, fc, order=4):
    return signal.sosfilt(signal.butter(order, fc, "high", fs=SR, output="sos"), x)


def bp(x, lo, hi, order=3):
    return signal.sosfilt(signal.butter(order, [lo, min(hi, SR * 0.49)], "band", fs=SR, output="sos"), x)


def sweep_band(d, f0, f1, q=2.0, curve=1.0):
    """White noise through a band-pass whose centre sweeps from f0 to f1 (exponential)."""
    n = int(d * SR)
    x = rng.standard_normal(n)
    out = np.zeros(n)
    blk = 512
    zi = None
    for i in range(0, n, blk):
        f = f0 * (f1 / f0) ** ((i / n) ** curve)
        w = [max(20, f / (1 + 0.5 / q)), min(SR * 0.45, f * (1 + 0.5 / q))]
        sos = signal.butter(2, w, "band", fs=SR, output="sos")
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        y, zi = signal.sosfilt(sos, x[i:i + blk], zi=zi)
        out[i:i + blk] = y
    return out


def sweep_osc(d, f0, f1, harmonics=(1.0,), curve=1.0):
    """Oscillator whose pitch glides exponentially from f0 to f1; harmonics = amplitudes of partials."""
    t = T(d)
    f = f0 * (f1 / f0) ** ((t / d) ** curve)
    ph = 2 * np.pi * np.cumsum(f) / SR
    out = np.zeros_like(t)
    for k, a in enumerate(harmonics, start=1):
        out += a * np.sin(ph * k)
    return out


def env(n, attack, release, curve=2.0):
    """Attack/release envelope in seconds across n samples."""
    a, r = max(int(attack * SR), 1), max(int(release * SR), 1)
    e = np.ones(n)
    e[:a] = np.linspace(0, 1, min(a, n)) ** curve
    r = min(r, n)
    e[n - r:] *= np.linspace(1, 0, r) ** curve
    return e


def expdecay(d, tau):
    return np.exp(-T(d) / tau)


def sat(x, drive=2.0):
    return np.tanh(x * drive) / np.tanh(drive)


def impulses(d, density_start, density_end, seed_gain=1.0, decay=0.004, bright=3000):
    """Random electrical crackle: clicks whose rate ramps from density_start to density_end (per second)."""
    n = int(d * SR)
    out = np.zeros(n)
    t = np.arange(n) / SR
    rate = density_start + (density_end - density_start) * (t / d)
    hits = rng.random(n) < rate / SR
    idx = np.nonzero(hits)[0]
    for i in idx:
        ln = int(decay * SR * (1 + rng.random() * 3))
        seg = rng.standard_normal(min(ln, n - i)) * np.exp(-np.arange(min(ln, n - i)) / (ln / 4.0))
        out[i:i + len(seg)] += seg * (0.4 + rng.random()) * seed_gain
    return hp(out, bright * 0.4, 2)


def reverb(x, rt=2.0, mix=0.3, damp=4000, predelay=0.0):
    n = int(rt * 1.2 * SR)
    ir = rng.standard_normal(n) * np.exp(-np.arange(n) / SR * 6.9 / rt)
    ir = lp(ir, damp, 2)
    ir[0] = 0
    ir = np.concatenate([np.zeros(int(predelay * SR)), ir])
    wet = signal.fftconvolve(x, ir)[:len(x)]
    wet *= np.max(np.abs(x)) / (np.max(np.abs(wet)) + 1e-9)
    return x * (1 - mix) + wet * mix


def reverb_tail(x, rt=2.0, mix=0.3, damp=4000, extra=1.0):
    """Reverb that is allowed to ring on after the dry sound ends."""
    x = np.concatenate([x, np.zeros(int(extra * SR))])
    return reverb(x, rt, mix, damp)


def periodic_noise(d, shape, seed=None):
    """Noise that repeats exactly every d seconds. shape(f_hz) gives the spectral magnitude."""
    n = int(round(d * SR))
    f = np.fft.rfftfreq(n, 1 / SR)
    mag = shape(f)
    ph = rng.random(len(f)) * 2 * np.pi
    spec = mag * np.exp(1j * ph)
    spec[0] = 0
    x = np.fft.irfft(spec, n)
    return x / (np.std(x) + 1e-9)


def loop_tone(d, f, phase=0.0):
    """A sine with a whole number of cycles per loop (frequency is snapped)."""
    f = max(1, round(f * d)) / d
    return np.sin(2 * np.pi * f * T(d) + phase)


def loop_lfo(d, cycles, phase=0.0):
    return np.sin(2 * np.pi * cycles * T(d) / d + phase)


def norm(x, peak=0.89):
    return x / (np.max(np.abs(x)) + 1e-9) * peak


def fade_ends(x, a=0.004, r=0.02):
    return x * env(len(x), a, r, 1.0)


# ------------------------------------------------------------------ mastering
# Loudness targets: A-weighted level (dBFS) of the loudest half second. Sounds that are mostly sub-bass are inaudible on
# ordinary speakers/headphones, so we manage the bass, add presence, and set levels by perceived (A-weighted) loudness.
LOUD = {"forge_hum": -21, "forge_hum_far": -23, "forge_produce": -22, "forge_start": -15, "forge_stop": -18,
        "rift_charge": -14, "rift_launch": -12, "rift_hit": -11, "rift_boom": -12, "rift_boom_far": -20,
        "rift_tear": -15, "rift_ambient": -19, "rift_ambient_far": -22,
        "tendril_ambient": -16, "tendril_attack": -13, "tendril_hurt": -14, "tendril_death": -15}


def a_weight(f):
    f2 = np.maximum(f, 1.0) ** 2
    return (12194 ** 2 * f2 ** 2) / ((f2 + 20.6 ** 2) * np.sqrt((f2 + 107.7 ** 2) * (f2 + 737.9 ** 2)) * (f2 + 12194 ** 2))


def master(name, x):
    n = len(x)
    f = np.fft.rfftfreq(n, 1 / SR)
    fl = np.maximum(f, 1.0)
    g = 1 / np.sqrt(1 + (30.0 / fl) ** 4)                                        # no DC / infrasound rumble
    if name.endswith("_far"):
        g = g / np.sqrt(1 + (55.0 / fl) ** 4)                                    # distant sounds live in the low-mids, not the sub
        g = g * (1 + 0.8 * np.exp(-((np.log2(fl / 160.0)) / 1.0) ** 2))
    else:
        t = np.clip((f - 60.0) / 110.0, 0, 1)
        g = g * (0.5 + 0.5 * t * t * (3 - 2 * t))                                # bass shelf: about -6 dB under 60 Hz
        g = g * (1 + 0.45 * np.exp(-((np.log2(fl / 1100.0)) / 1.4) ** 2))       # presence
    x = np.fft.irfft(np.fft.rfft(x) * g, n)                                      # zero-phase EQ: loops stay seamless
    a = np.fft.irfft(np.fft.rfft(x) * a_weight(f), n)
    w = max(1, int(0.5 * SR))
    c = np.concatenate([[0], np.cumsum(a ** 2)])
    best = np.max((c[w:] - c[:-w]) / w) if n > w else np.mean(a ** 2)
    cur = 10 * np.log10(best + 1e-12)
    x = x * 10 ** ((LOUD.get(name, -16) - cur) / 20)
    th = 0.55                                                                    # soft limiter
    ax = np.abs(x)
    x = np.where(ax > th, np.sign(x) * (th + (1 - th) * np.tanh((ax - th) / (1 - th))), x)
    return x / (np.max(np.abs(x)) + 1e-9) * 0.93


def write(name, x, peak=0.89):
    x = master(name, x)
    pcm = (np.clip(x, -1, 1) * 32767).astype(np.int16)
    with tempfile.TemporaryDirectory() as tmp:
        wav = os.path.join(tmp, "a.wav")
        wavfile.write(wav, SR, pcm)
        os.makedirs(OUT, exist_ok=True)
        dest = os.path.join(OUT, name + ".ogg")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", wav, "-ac", "1", "-c:a", "libvorbis", "-q:a", "4", dest], check=True)
    print("wrote %-18s %5.2fs  rms %.3f  peak %.2f  %d KB" % (name, len(x) / SR, np.sqrt(np.mean(x ** 2)), np.max(np.abs(x)),
                                                              os.path.getsize(dest) // 1024))


# ------------------------------------------------------------------ machine
def forge_hum(far=False):
    d = 4.0
    t = T(d)
    base = 55.0
    x = np.zeros_like(t)
    for k, a in enumerate([1.0, 0.6, 0.38, 0.26, 0.18, 0.12, 0.08], start=1):
        x += a * loop_tone(d, base * k, rng.random() * 6.28) * (0.8 + 0.2 * loop_lfo(d, k + 1, k))
        x += a * 0.6 * loop_tone(d, base * k + 0.75, rng.random() * 6.28)           # slow beating
    x *= 0.8 + 0.2 * loop_lfo(d, 2)
    buzz = loop_tone(d, 120) * (0.5 + 0.5 * loop_lfo(d, 32)) * 0.12
    air = periodic_noise(d, lambda f: np.where((f > 700) & (f < 3000), 1.0 / (1 + f / 900), 0)) * 0.05
    if far:
        x = clp(x + buzz * 0.4, 420, 4)
        x += clp(periodic_noise(d, lambda f: np.where((f > 60) & (f < 400), 1.0, 0)), 380, 2) * 0.3
        write("forge_hum_far", norm(x) * 0.9)
    else:
        x = clp(x + buzz + air, 3200, 3)
        x = sat(x / np.max(np.abs(x)), 1.4)
        write("forge_hum", norm(x) * 0.7)


def forge_start():
    d = 3.6
    n = int(d * SR)
    t = T(d)
    spin = sweep_osc(d, 38, 210, (1.0, 0.5, 0.33, 0.2), curve=1.8) * (0.2 + 0.8 * (t / d) ** 1.4)
    whine = sweep_osc(d, 220, 1250, (1.0, 0.3), curve=2.2) * 0.12 * (t / d) ** 2
    air = sweep_band(d, 160, 5200, 1.2, 1.6) * 0.5 * (t / d) ** 1.3
    thump = lp(white(0.5), 90, 4) * expdecay(0.5, 0.11) * 8
    thump = np.concatenate([thump, np.zeros(n - len(thump))])
    zaps = impulses(d, 3, 40, 1.4) * 0.5 * (t / d)
    chord = sum(np.sin(2 * np.pi * f * t + rng.random() * 6.28) for f in (82.4, 123.5, 164.8, 246.9)) * 0.12
    chord *= np.clip((t - 1.8) / 1.5, 0, 1) ** 2
    x = sat(spin + whine + air + thump + zaps + chord, 1.8)
    x = reverb_tail(x, 1.4, 0.22, 3500, 0.8)
    write("forge_start", fade_ends(x, 0.002, 0.15))


def forge_stop():
    d = 2.8
    n = int(d * SR)
    t = T(d)
    spin = sweep_osc(d, 190, 28, (1.0, 0.5, 0.3), curve=0.55) * np.exp(-t / 1.1)
    air = sweep_band(d, 3500, 140, 1.2, 0.8) * 0.4 * np.exp(-t / 0.9)
    clunk = lp(white(0.6), 120, 3) * expdecay(0.6, 0.09) * 6
    clunk = np.concatenate([np.zeros(int(1.9 * SR)), clunk, np.zeros(n)])[:n]
    x = sat(spin + air + clunk, 1.5)
    x = reverb_tail(x, 1.2, 0.2, 3000, 0.6)
    write("forge_stop", fade_ends(x, 0.004, 0.2))


# ------------------------------------------------------------------ the wave: charge, launch, hit, boom
def rift_charge():
    d = 4.0          # matches WAVE_CHARGE (80 ticks)
    n = int(d * SR)
    t = T(d)
    p = t / d
    sub = np.sin(2 * np.pi * np.cumsum(30 + 40 * p ** 2) / SR) * (0.2 + 0.8 * p ** 1.5)
    riser = sweep_osc(d, 70, 1500, (1.0, 0.45, 0.28, 0.15), curve=2.3) * 0.28 * p ** 1.6
    riser2 = sweep_osc(d, 73, 1560, (1.0, 0.45, 0.28), curve=2.3) * 0.25 * p ** 1.6          # detuned twin = shimmer
    air = sweep_band(d, 180, 7500, 1.0, 1.9) * 0.55 * p ** 1.7
    trem = 0.6 + 0.4 * np.sin(2 * np.pi * np.cumsum(2 + 24 * p ** 2) / SR)
    crackle = impulses(d, 4, 160, 1.6) * 0.5 * p
    x = (sub * 1.1 + (riser + riser2) * trem + air + crackle)
    x = sat(x, 1.6)
    x = reverb(x, 1.8, 0.2, 5000)
    x *= env(n, 0.05, 0.03, 1.0)
    write("rift_charge", x)


def rift_launch():
    d = 3.2
    n = int(d * SR)
    t = T(d)
    burst = sweep_band(d, 400, 9000, 0.9, 0.3) * np.exp(-t / 0.5)
    whoosh = sweep_band(d, 140, 3200, 1.0, 0.7) * np.exp(-t / 1.4) * 0.8
    thud = sweep_osc(0.8, 140, 28, (1.0, 0.5), 0.5) * expdecay(0.8, 0.22)
    thud = np.concatenate([thud, np.zeros(n - len(thud))]) * 1.4
    zap = sweep_osc(0.6, 2600, 140, (1.0, 0.4, 0.2), 0.35) * expdecay(0.6, 0.12)
    zap = np.concatenate([zap, np.zeros(n - len(zap))]) * 0.7
    rising = sweep_osc(d, 200, 1800, (1.0, 0.3), 1.0) * 0.12 * np.exp(-t / 1.2)
    x = sat(burst + whoosh + thud + zap + rising + impulses(d, 90, 4, 1.2) * 0.5, 1.7)
    x = reverb_tail(x, 1.6, 0.22, 4500, 0.4)
    write("rift_launch", fade_ends(x, 0.001, 0.4))


def rift_hit():
    """The strike on the rift: a sharp crack, a deep body blow and glassy ringing."""
    d = 4.0
    n = int(d * SR)
    t = T(d)
    crack = hp(white(d), 1500, 2) * expdecay(d, 0.05) * 1.6
    boom = sweep_osc(d, 110, 20, (1.0, 0.5, 0.3), 0.35) * np.exp(-t / 0.65) * 1.2
    body = lp(white(d), 260, 3) * np.exp(-t / 0.55) * 2.5
    ring = sum(np.sin(2 * np.pi * f * t + rng.random() * 6.28) * np.exp(-t / (0.9 + 0.4 * rng.random())) * a
               for f, a in ((880, .10), (1320, .08), (1975, .06), (2960, .045), (4210, .03)))
    sparks = impulses(d, 260, 4, 1.4) * np.exp(-t / 0.7) * 0.9
    x = sat(crack + boom + body + ring + sparks, 2.0)
    x = reverb_tail(x, 2.2, 0.28, 4500, 0.8)
    write("rift_hit", fade_ends(x, 0.0005, 0.5))


def rift_boom():
    d = 7.0
    n = int(d * SR)
    t = T(d)
    hit = lp(white(d), 700, 2) * np.exp(-t / 0.28) * 3.0
    drop = sweep_osc(d, 96, 17, (1.0, 0.5, 0.25), 0.3) * np.exp(-t / 1.5) * 1.6
    rumble = lp(white(d), 140, 3) * (np.exp(-t / 2.4) * 1.2) * (0.7 + 0.3 * np.sin(2 * np.pi * 6.5 * t))
    cr = hp(white(d), 2500, 2) * np.exp(-t / 0.035) * 1.1
    debris = impulses(d, 60, 2, 1.5, 0.006, 900) * np.exp(-t / 2.5) * 0.55
    swell = sweep_osc(d, 45, 38, (1.0,), 1.0) * np.clip(t - 0.2, 0, 1) * np.exp(-t / 3.0) * 0.5
    x = sat(hit + drop + rumble + cr + debris + swell, 2.2)
    x = reverb_tail(x, 3.2, 0.34, 3500, 1.5)
    write("rift_boom", fade_ends(x, 0.0005, 1.2))


def rift_boom_far():
    """What the boom sounds like from a long way off: it arrives late, muffled, and rolls on for ages."""
    d = 10.0
    n = int(d * SR)
    t = T(d)
    delay = 1.0
    body = lp(white(d), 300, 4) * np.clip((t - delay) / 0.6, 0, 1) ** 2 * np.exp(-(t - delay).clip(0) / 3.3) * 2.2
    drop = sweep_osc(d, 70, 20, (1.0, 0.5), 0.3) * np.clip((t - delay + 0.1) / 0.5, 0, 1) * np.exp(-(t - delay).clip(0) / 2.4) * 1.0
    roll = lp(white(d), 220, 3) * (0.6 + 0.4 * np.sin(2 * np.pi * 3.2 * t)) * np.clip((t - delay - 0.8) / 1.5, 0, 1) * np.exp(-(t - delay).clip(0) / 4.0)
    x = sat(body + drop + roll, 1.8)
    x = lp(x, 420, 3)
    write("rift_boom_far", fade_ends(x, 0.01, 2.0))


def rift_tear():
    """Reality ripping: played when a rift first opens."""
    d = 6.0
    n = int(d * SR)
    t = T(d)
    p = t / d
    rip = sweep_band(d, 300, 5200, 1.1, 0.7) * (p ** 0.8) * np.exp(-p * 1.2)
    crackle = impulses(d, 30, 220, 1.8, 0.005, 1200) * (0.4 + 0.6 * np.sin(np.pi * p) ** 2)
    groan = sweep_osc(d, 38, 78, (1.0, 0.6, 0.3), 1.0) * np.sin(np.pi * p) * 0.8
    shriek = sweep_osc(d, 600, 2400, (1.0, 0.4), 2.0) * 0.07 * np.clip((p - 0.4) / 0.4, 0, 1) * np.exp(-(p - 0.4).clip(0) * 4)
    bang = lp(white(1.5), 220, 3) * expdecay(1.5, 0.35) * 3
    bang = np.concatenate([np.zeros(int(2.8 * SR)), bang, np.zeros(n)])[:n]
    x = sat(rip + crackle + groan + shriek + bang, 1.8)
    x = reverb_tail(x, 2.8, 0.3, 4000, 1.0)
    write("rift_tear", fade_ends(x, 0.01, 0.9))


# ------------------------------------------------------------------ rift ambience (seamless loops)
def rift_ambient(far=False):
    d = 8.0
    t = T(d)
    sub = (loop_tone(d, 33, 0) + 0.7 * loop_tone(d, 49.5, 1) + 0.55 * loop_tone(d, 66, 2) + 0.3 * loop_tone(d, 99, 3))
    sub *= 0.7 + 0.3 * loop_lfo(d, 3)
    throb = loop_tone(d, 41, 0) * (0.5 + 0.5 * loop_lfo(d, 4, 1.0)) ** 2 * 0.8
    wind = periodic_noise(d, lambda f: np.where((f > 90) & (f < 1600), np.exp(-((np.log(np.maximum(f, 1) / 380.0)) / 0.9) ** 2), 0))
    wind *= (0.5 + 0.5 * loop_lfo(d, 1, 2.0)) * (0.7 + 0.3 * loop_lfo(d, 3, 0.4))
    # choir-ish tones that slowly swell in and out
    choir = (loop_tone(d, 196, 0) * (0.5 + 0.5 * loop_lfo(d, 1, 0)) + loop_tone(d, 233.1, 1) * (0.5 + 0.5 * loop_lfo(d, 2, 1.7)) +
             loop_tone(d, 293.7, 2) * (0.5 + 0.5 * loop_lfo(d, 1, 3.3)))
    whisper = periodic_noise(d, lambda f: np.where((f > 2200) & (f < 8000), 1 / (1 + (f - 2200) / 2500), 0))
    whisper *= np.clip(loop_lfo(d, 5, 0.5) * loop_lfo(d, 3, 2.0), 0, 1) * 1.4
    spark = impulses(d, 6, 6, 1.2, 0.004, 1800)
    # make the sparks loop by wrapping their tail around the start
    k = int(0.05 * SR)
    spark[:k] += spark[-k:] * 0.0
    groan = np.zeros_like(t)
    gi = int(1.0 * SR)
    gl = int(3.2 * SR)
    g = sweep_osc(3.2, 120, 58, (1.0, 0.6, 0.3), 0.9) * np.hanning(gl) * 0.8
    groan[gi:gi + gl] = g
    if far:
        x = lp(sub * 1.2 + throb * 1.3 + groan * 0.8, 170, 4) + lp(wind, 170, 2) * 0.3
        x = x / np.max(np.abs(x))
        write("rift_ambient_far", x * 0.9)
    else:
        x = sub * 0.8 + throb * 0.9 + wind * 0.5 + choir * 0.08 + whisper * 0.12 + spark * 0.06 + groan * 0.9
        x = sat(x / np.max(np.abs(x)), 1.3)
        write("rift_ambient", x * 0.85)


# ------------------------------------------------------------------ the tendril creature
def tendril_ambient():
    d = 3.5
    n = int(d * SR)
    t = T(d)
    p = t / d
    f = 62 + 22 * np.sin(2 * np.pi * 1.7 * t) * p + 30 * p
    ph = 2 * np.pi * np.cumsum(f) / SR
    voice = sum(np.sin(ph * k) / k for k in range(1, 9))
    formant = bp(voice, 300, 900) * 2 + bp(voice, 1500, 2600) * 0.8
    wet = lp(white(d), 900, 2) * (0.5 + 0.5 * np.sin(2 * np.pi * 9 * t)) ** 3 * 0.5
    x = sat((formant + wet + voice * 0.3) * np.sin(np.pi * p) ** 1.2, 1.5)
    x = reverb(x, 1.8, 0.28, 3500)
    write("tendril_ambient", fade_ends(x, 0.05, 0.4))


def tendril_attack():
    d = 1.4
    n = int(d * SR)
    t = T(d)
    whip = hp(white(0.25), 1800, 2) * expdecay(0.25, 0.018) * 2.2
    whip = np.concatenate([np.zeros(int(0.30 * SR)), whip, np.zeros(n)])[:n]
    swoosh = sweep_band(d, 500, 4200, 1.0, 0.8) * np.exp(-((t - 0.25) / 0.2) ** 2) * 0.9
    shriek = sweep_osc(d, 1700, 650, (1.0, 0.5, 0.3), 0.6) * np.exp(-t / 0.4) * 0.28 * (0.6 + 0.4 * np.sin(2 * np.pi * 38 * t))
    thump = lp(white(0.4), 150, 3) * expdecay(0.4, 0.08) * 3
    thump = np.concatenate([np.zeros(int(0.30 * SR)), thump, np.zeros(n)])[:n]
    x = sat(whip + swoosh + shriek + thump, 1.8)
    x = reverb_tail(x, 1.0, 0.18, 4500, 0.3)
    write("tendril_attack", fade_ends(x, 0.002, 0.2))


def tendril_hurt():
    d = 0.7
    t = T(d)
    s = sweep_osc(d, 1400, 520, (1.0, 0.5, 0.3), 0.7) * np.exp(-t / 0.25) * (0.6 + 0.4 * np.sin(2 * np.pi * 45 * t))
    w = lp(white(d), 1500, 2) * np.exp(-t / 0.12) * 0.8
    x = sat(s * 0.6 + w, 1.8)
    x = reverb_tail(x, 0.8, 0.2, 4000, 0.2)
    write("tendril_hurt", fade_ends(x, 0.002, 0.15))


def tendril_death():
    d = 2.8
    t = T(d)
    p = t / d
    s = sweep_osc(d, 900, 70, (1.0, 0.6, 0.35, 0.2), 0.45) * np.exp(-t / 1.1) * (0.55 + 0.45 * np.sin(2 * np.pi * (30 - 22 * p) * t))
    w = sweep_band(d, 3000, 150, 1.0, 0.8) * np.exp(-t / 0.9) * 0.7
    c = impulses(d, 120, 5, 1.4) * np.exp(-t / 1.0) * 0.6
    x = sat(s * 0.5 + w + c, 1.7)
    x = reverb_tail(x, 1.6, 0.26, 4000, 0.6)
    write("tendril_death", fade_ends(x, 0.002, 0.5))



# ================================================================== v2: bigger, more cinematic versions
def tv_lowpass(x, fc):
    """Low-pass filter whose cutoff follows fc (Hz, one value per sample)."""
    n = len(x)
    out = np.zeros(n)
    blk = 256
    zi = None
    for i in range(0, n, blk):
        f = float(np.clip(fc[min(i + blk // 2, n - 1)], 40, SR * 0.45))
        sos = signal.butter(2, f, "low", fs=SR, output="sos")
        if zi is None:
            zi = np.zeros((sos.shape[0], 2))
        y, zi = signal.sosfilt(sos, x[i:i + blk], zi=zi)
        out[i:i + blk] = y
    return out


def saw_stack(d, f0, f1=None, cents=(-12, 0, 12), harmonics=24):
    """Several slightly detuned sawtooth voices (additive, band-limited), optionally gliding from f0 to f1."""
    t = T(d)
    f = np.full_like(t, f0) if f1 is None else f0 * (f1 / f0) ** (t / d)
    top = max(f0, f1 or f0)
    kmax = int(max(2, min(harmonics, 9000 / top)))
    out = np.zeros_like(t)
    for c in cents:
        ph = 2 * np.pi * np.cumsum(f * 2 ** (c / 1200)) / SR
        r0 = rng.random() * 6.28
        for k in range(1, kmax + 1):
            out += np.sin(k * ph + r0 * k) / k
    return out / len(cents)


def braam(d, notes=(36.7, 55.0, 73.4, 110.0), open_to=2600, tau=1.6, attack=0.02, drive=3.0, amps=(1.0, 0.8, 0.6, 0.35)):
    """The big cinematic brass blast: detuned low saws, a filter that flings open and slowly closes, heavy saturation."""
    t = T(d)
    x = sum(saw_stack(d, f, cents=(-14, -5, 5, 14)) * a for f, a in zip(notes, amps))
    fc = 330 + (open_to - 330) * np.minimum(1, t / max(attack * 6, 0.05)) * np.exp(-t / (tau * 0.7))
    x = tv_lowpass(x, fc)
    env = np.minimum(1, t / attack) * np.exp(-t / tau)
    return sat(x / (np.max(np.abs(x)) + 1e-9) * env, drive)


def thumps(d, start, first_gap, ratio, min_gap, freq=52.0, amp0=0.3, amp1=1.0):
    """A heartbeat that speeds up: a run of sub-bass thumps whose spacing shrinks by `ratio` each time."""
    out = np.zeros(int(d * SR))
    tt, gap = start, first_gap
    while tt < d - 0.15:
        ln = int(0.11 * SR)
        i = int(tt * SR)
        seg = np.sin(2 * np.pi * freq * np.arange(ln) / SR) * np.exp(-np.arange(ln) / (0.03 * SR))
        a = amp0 + (amp1 - amp0) * (tt / d)
        n = min(ln, len(out) - i)
        out[i:i + n] += seg[:n] * a
        gap = max(min_gap, gap * ratio)
        tt += gap
    return out


def choir(d, f0, formants=((700, 120, 1.0), (1150, 140, 0.7), (2600, 220, 0.35)), kmax=40, seed_cycles=1):
    """A vowel-like pad: harmonics of f0 weighted by 'ah' formants, each swelling on its own slow cycle (loops seamlessly)."""
    out = np.zeros(int(round(d * SR)))
    for k in range(1, kmax + 1):
        f = k * f0
        if f > 5200:
            break
        amp = sum(a * np.exp(-((f - fc) / bw) ** 2) for fc, bw, a in formants) / np.sqrt(k)
        if amp < 0.02:
            continue
        out += amp * loop_tone(d, f, rng.random() * 6.28) * (0.65 + 0.35 * loop_lfo(d, seed_cycles + (k % 3), k))
    return out


def forge_start():
    d = 4.2
    n = int(d * SR)
    t = T(d)
    p = t / d
    spin = sweep_osc(d, 38, 210, (1.0, 0.5, 0.33, 0.2), curve=1.8) * (0.2 + 0.8 * p ** 1.4)
    whine = sweep_osc(d, 220, 1250, (1.0, 0.3), curve=2.2) * 0.12 * p ** 2
    air = sweep_band(d, 160, 5200, 1.2, 1.6) * 0.5 * p ** 1.3
    thump = lp(white(0.5), 90, 4) * expdecay(0.5, 0.11) * 8
    thump = np.concatenate([thump, np.zeros(n - len(thump))])
    zaps = impulses(d, 3, 40, 1.4) * 0.5 * p
    swell = braam(d, (41.2, 61.7, 82.4), 1600, 1.6, 0.9, 2.2, (1.0, 0.7, 0.5)) * np.clip(t / 2.4, 0, 1) ** 2 * 0.9
    x = sat(spin + whine + air + thump + zaps + swell, 1.8)
    x = reverb_tail(x, 1.8, 0.24, 3500, 0.9)
    write("forge_start", fade_ends(x, 0.002, 0.2))


def rift_charge():
    d = 4.0          # matches WAVE_CHARGE (80 ticks)
    n = int(d * SR)
    t = T(d)
    p = t / d
    s1 = tv_lowpass(saw_stack(d, 55, 880, (-12, 0, 12), 16), 200 + 9000 * p ** 2.2) * (0.12 + 0.88 * p ** 1.3)
    s2 = tv_lowpass(saw_stack(d, 110, 1760, (-9, 9), 12), 300 + 9000 * p ** 2.4) * (0.05 + 0.95 * p ** 1.8) * 0.6
    sub = np.sin(2 * np.pi * np.cumsum(28 + 30 * p ** 2) / SR) * (0.2 + 0.8 * p ** 1.5)
    pulse = thumps(d, 0.15, 0.62, 0.84, 0.075)
    air = sweep_band(d, 180, 7500, 1.0, 1.9) * 0.55 * p ** 1.7
    crackle = impulses(d, 4, 180, 1.6) * 0.5 * p
    x = s1 * 0.9 + s2 + sub * 1.0 + pulse * 1.6 + air * 0.55 + crackle * 0.5
    x = sat(x / (np.max(np.abs(x)) + 1e-9), 2.0)
    x = reverb(x, 2.0, 0.2, 5000)
    x *= env(n, 0.04, 0.10, 1.4)              # a sharp intake of breath right before the release
    write("rift_charge", x)


def rift_launch():
    d = 3.8
    n = int(d * SR)
    t = T(d)
    burst = sweep_band(d, 400, 9000, 0.9, 0.3) * np.exp(-t / 0.5)
    whoosh = sweep_band(d, 140, 3200, 1.0, 0.7) * np.exp(-t / 1.4) * 0.8
    thud = sweep_osc(0.8, 140, 28, (1.0, 0.5), 0.5) * expdecay(0.8, 0.22)
    thud = np.concatenate([thud, np.zeros(n - len(thud))]) * 1.4
    zap = sweep_osc(0.6, 2600, 140, (1.0, 0.4, 0.2), 0.35) * expdecay(0.6, 0.12)
    zap = np.concatenate([zap, np.zeros(n - len(zap))]) * 0.7
    blast = braam(d, (55.0, 82.4, 110.0), 3200, 0.7, 0.01, 3.0, (1.0, 0.7, 0.5)) * 0.8
    rising = sweep_osc(d, 200, 1800, (1.0, 0.3), 1.0) * 0.1 * np.exp(-t / 1.2)
    x = sat(burst + whoosh + thud + zap + blast + rising + impulses(d, 90, 4, 1.2) * 0.5, 1.9)
    x = reverb_tail(x, 2.0, 0.24, 4500, 0.5)
    write("rift_launch", fade_ends(x, 0.001, 0.5))


def rift_hit():
    """The strike on the rift: a braam, a crack, a body blow and glassy ringing."""
    d = 5.0
    n = int(d * SR)
    t = T(d)
    blast = braam(d, (36.7, 55.0, 73.4, 110.0, 146.8), 2800, 1.5, 0.012, 3.2, (1.0, 0.9, 0.7, 0.45, 0.3)) * 0.9
    crack = hp(white(d), 1500, 2) * expdecay(d, 0.045) * 1.8
    boom = sweep_osc(d, 120, 18, (1.0, 0.5, 0.3), 0.35) * np.exp(-t / 0.7) * 1.4
    body = lp(white(d), 300, 3) * np.exp(-t / 0.5) * 2.5
    ring = sum(np.sin(2 * np.pi * f * t + rng.random() * 6.28) * np.exp(-t / (1.0 + 0.5 * rng.random())) * a
               for f, a in ((880, .10), (1320, .08), (1975, .06), (2960, .045), (4210, .03)))
    sparks = impulses(d, 280, 4, 1.4) * np.exp(-t / 0.7) * 0.9
    x = sat(blast + crack + boom + body + ring + sparks, 2.2)
    x = reverb_tail(x, 3.0, 0.3, 4500, 1.0)
    write("rift_hit", fade_ends(x, 0.0005, 0.6))


def rift_boom():
    d = 8.0
    n = int(d * SR)
    t = T(d)
    hit = lp(white(d), 700, 2) * np.exp(-t / 0.28) * 3.0
    drop = sweep_osc(d, 96, 17, (1.0, 0.5, 0.25), 0.3) * np.exp(-t / 1.6) * 1.7
    rumble = lp(white(d), 140, 3) * (np.exp(-t / 2.6) * 1.3) * (0.7 + 0.3 * np.sin(2 * np.pi * 6.5 * t))
    cr = hp(white(d), 2500, 2) * np.exp(-t / 0.035) * 1.1
    debris = impulses(d, 60, 2, 1.5, 0.006, 900) * np.exp(-t / 2.8) * 0.55
    blast = braam(d, (30.9, 46.2, 61.7, 92.5), 1800, 3.0, 0.02, 3.0, (1.0, 0.9, 0.6, 0.4)) * 1.0
    x = sat(hit + drop + rumble + cr + debris + blast, 2.4)
    x = reverb_tail(x, 4.0, 0.36, 3500, 1.5)
    write("rift_boom", fade_ends(x, 0.0005, 1.4))


def rift_ambient(far=False):
    d = 8.0
    t = T(d)
    sub = (loop_tone(d, 33, 0) + 0.7 * loop_tone(d, 49.5, 1) + 0.55 * loop_tone(d, 66, 2) + 0.3 * loop_tone(d, 99, 3))
    sub *= 0.7 + 0.3 * loop_lfo(d, 3)
    throb = loop_tone(d, 41, 0) * (0.5 + 0.5 * loop_lfo(d, 4, 1.0)) ** 2 * 0.8
    wind = periodic_noise(d, lambda f: np.where((f > 90) & (f < 1600), np.exp(-((np.log(np.maximum(f, 1) / 380.0)) / 0.9) ** 2), 0))
    wind *= (0.5 + 0.5 * loop_lfo(d, 1, 2.0)) * (0.7 + 0.3 * loop_lfo(d, 3, 0.4))
    pad = (choir(d, 73.4, seed_cycles=1) + 0.8 * choir(d, 110.0, seed_cycles=2) + 0.6 * choir(d, 146.8, seed_cycles=1)
           + 0.5 * choir(d, 174.6, seed_cycles=3))                # D minor: a dread chord
    whisper = periodic_noise(d, lambda f: np.where((f > 2200) & (f < 8000), 1 / (1 + (f - 2200) / 2500), 0))
    whisper *= np.clip(loop_lfo(d, 5, 0.5) * loop_lfo(d, 3, 2.0), 0, 1) * 1.4
    spark = impulses(d, 6, 6, 1.2, 0.004, 1800)
    groan = np.zeros_like(t)
    gi, gl = int(1.0 * SR), int(3.2 * SR)
    groan[gi:gi + gl] = sweep_osc(3.2, 120, 58, (1.0, 0.6, 0.3), 0.9) * np.hanning(gl) * 0.8
    if far:
        x = clp(sub * 1.0 + throb * 1.0 + groan * 0.8, 400, 4) + clp(wind, 380, 2) * 0.5 + clp(pad, 520, 3) * 0.6
        x = x / np.max(np.abs(x))
        write("rift_ambient_far", x * 0.9)
    else:
        pad = pad / (np.max(np.abs(pad)) + 1e-9)
        x = sub * 0.8 + throb * 0.9 + wind * 0.5 + pad * 3.2 + whisper * 0.12 + spark * 0.06 + groan * 0.9
        x = sat(x / np.max(np.abs(x)), 1.3)
        write("rift_ambient", x * 0.85)



def forge_start():
    d = 4.2
    n = int(d * SR)
    t = T(d)
    p = t / d
    spin = sweep_osc(d, 38, 210, (1.0, 0.5, 0.33, 0.2), curve=1.8) * (0.25 + 0.75 * p ** 1.4)
    whirr = sweep_osc(d, 260, 1400, (1.0, 0.5, 0.3), 1.6) * (0.25 + 0.75 * p ** 1.2) * 0.35        # mid-range from the very first moment
    whine = sweep_osc(d, 220, 1250, (1.0, 0.3), curve=2.2) * 0.12 * p ** 2
    air = sweep_band(d, 300, 5200, 1.2, 1.4) * (0.3 + 0.7 * p ** 1.1) * 0.5
    # power-on: relay clunk, a zap and a thump at t = 0
    clunk = lp(white(d), 1500, 2) * np.exp(-t / 0.035) * 3.5 + hp(white(d), 2500, 2) * np.exp(-t / 0.012) * 2.0
    zap = sweep_osc(d, 2400, 120, (1.0, 0.4), 0.35) * np.exp(-t / 0.18) * 0.9
    thump = lp(white(d), 120, 4) * np.exp(-t / 0.12) * 6
    zaps = impulses(d, 8, 50, 1.4) * 0.5 * (0.3 + 0.7 * p)
    swell = braam(d, (41.2, 61.7, 82.4), 1600, 1.6, 0.9, 2.2, (1.0, 0.7, 0.5)) * np.clip(t / 2.4, 0, 1) ** 2 * 0.9
    x = sat(spin + whirr + whine + air + clunk + zap + thump + zaps + swell, 1.8)
    x = reverb_tail(x, 1.8, 0.24, 3500, 0.9)
    write("forge_start", fade_ends(x, 0.001, 0.2))


def rift_charge():
    d = 4.0          # matches WAVE_CHARGE (80 ticks)
    n = int(d * SR)
    t = T(d)
    p = t / d
    s1 = tv_lowpass(saw_stack(d, 55, 880, (-12, 0, 12), 16), 700 + 9000 * p ** 2.2) * (0.30 + 0.70 * p ** 1.3)
    s2 = tv_lowpass(saw_stack(d, 110, 1760, (-9, 9), 12), 900 + 9000 * p ** 2.4) * (0.15 + 0.85 * p ** 1.8) * 0.7
    voice = sweep_osc(d, 330, 3000, (1.0, 0.4, 0.2), 1.5) * (0.12 + 0.88 * p ** 2) * 0.35      # an electric whine, audible from the start
    sub = np.sin(2 * np.pi * np.cumsum(28 + 30 * p ** 2) / SR) * (0.2 + 0.8 * p ** 1.5)
    pulse = thumps(d, 0.15, 0.62, 0.84, 0.075, freq=70.0)
    air = sweep_band(d, 300, 7500, 1.0, 1.5) * (0.25 + 0.75 * p ** 1.2) * 0.55
    crackle = impulses(d, 12, 180, 1.6) * 0.5 * (0.2 + 0.8 * p)
    x = s1 * 0.9 + s2 + voice + sub * 0.7 + pulse * 1.4 + air * 0.55 + crackle * 0.5
    x = sat(x / (np.max(np.abs(x)) + 1e-9), 2.0)
    x = reverb(x, 2.0, 0.2, 5000)
    x *= env(n, 0.03, 0.06, 1.2)              # a quick intake of breath right before the release
    write("rift_charge", x)


if __name__ == "__main__":
    forge_hum(False)
    forge_hum(True)
    forge_start()
    forge_stop()
    rift_charge()
    rift_launch()
    rift_hit()
    rift_boom()
    rift_boom_far()
    rift_tear()
    rift_ambient(False)
    rift_ambient(True)
    tendril_ambient()
    tendril_attack()
    tendril_hurt()
    tendril_death()
