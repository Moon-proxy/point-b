"""Records the assistant's phrases with several open Russian voices and picks the best ones.

Runs on the build server (it downloads the models): ci/phrases.sh.

1. Every candidate voice says a probe set of pieces. Each recording is rated by UTMOS (a
   predictor of how natural speech sounds, 1..5) and read back by a speech recogniser, so a
   voice that garbles words is dropped. The voice's pitch tells a woman's voice from a man's.
2. The best women's and men's voices record every piece (tools/phrases.py); the pieces are
   trimmed, brought to one loudness and stored as Opus.
3. A sample to listen to: the best voices of each kind saying real warnings, put together
   exactly the way the app does it.

Output in work/report: scores.txt, choice.json, samples.mp3, packs/<voice>/ (pieces + index.json).
"""
import json
import os
import re
import subprocess
import sys
import time
import urllib.request
import wave

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
# PHRASE_LANG: "ru" (tools/phrases.py) or "uk" (tools/phrases_uk.py)
LANG = os.environ.get("PHRASE_LANG", "ru")
if LANG == "uk":
    import phrases_uk as phrases  # noqa: E402
else:
    import phrases  # noqa: E402

OUT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else "work/report")
TMP = os.path.abspath("work/tmp")
os.makedirs(OUT, exist_ok=True)
os.makedirs(TMP, exist_ok=True)

# PHRASE_VOICES="f1=silero-v5_6_ru-kseniya,m1=..." records just these voices under these names
# (no comparison); without it every voice is compared and the best are kept.
ONLY = dict(x.split("=", 1) for x in os.environ.get("PHRASE_VOICES", "").split(",") if "=" in x)

PAUSE_COMMA_MS = 150
PAUSE_STOP_MS = 350
KEEP_PER_KIND = 2      # full packs: the best two women's and the best two men's voices
SAMPLE_PER_KIND = 3    # voices in the sample to listen to


def log(*a):
    print(*a, flush=True)


# ---------------------------------------------------------------- candidate voices

class Voice:
    def __init__(self, cid, engine, licence, say):
        self.cid = cid
        self.engine = engine
        self.licence = licence
        self.say = say          # stressed text -> (float32 samples, rate)
        self.say_ssml = None    # the same for SSML, when the voice reads it
        self.score = 0.0
        self.cer = 1.0
        self.pitch = 0.0
        self.kind = "?"


def silero_voices():
    import torch
    torch.set_num_threads(max(1, os.cpu_count() or 2))
    path = os.path.join(TMP, "models.yml")
    urllib.request.urlretrieve("https://raw.githubusercontent.com/snakers4/silero-models/master/models.yml", path)
    import yaml
    tts = yaml.safe_load(open(path))["tts_models"]
    wanted = []
    for lang, models in tts.items():
        for mid, v in models.items():
            pkg = (v.get("latest") or {}).get("package", "")
            log("silero model:", lang, mid, pkg)
            if not pkg or "nostress" in mid:
                continue
            if ONLY and not any(c.startswith("silero-%s-" % mid) for c in ONLY.values()):
                continue
            if LANG == "uk":
                # the Ukrainian models, and the models of many languages that may have Ukrainian voices
                if (lang == "ua" and re.match(r"^v[345]", mid)) or (mid.startswith("v5") and "cis" in mid):
                    wanted.append((lang, mid, pkg))
            elif mid.startswith("v5") and (lang == "ru" or "cis" in mid):
                wanted.append((lang, mid, pkg))
    out = []
    for lang, mid, pkg in wanted:
        local = os.path.join(TMP, mid + ".pt")
        try:
            if not os.path.exists(local):
                urllib.request.urlretrieve(pkg, local)
            model = torch.package.PackageImporter(local).load_pickle("tts_models", "model")
            model.to(torch.device("cpu"))
        except Exception as e:
            log("silero", mid, "failed to load:", e)
            continue
        speakers = list(getattr(model, "speakers", []) or [])
        if LANG == "uk":
            if lang != "ua":
                log("silero", mid, "has the voices:", speakers)
                speakers = [s for s in speakers if re.match(r"^(ukr|ua|uk)[_-]", s)]
        elif not re.match(r"^v5(_\d+)?_ru$", mid):
            # the Russian models speak Russian with every voice; of the others only the ru_ voices do
            speakers = [s for s in speakers if s.startswith("ru_")]
        speakers = [s for s in speakers if s != "random"]
        if ONLY:
            speakers = [s for s in speakers if "silero-%s-%s" % (mid, s) in ONLY.values()]
        log("silero", mid, "voices:", speakers)
        licence = "MIT (Silero CIS)" if "cis" in mid else "CC BY-NC 4.0 (Silero)"

        def spellings(text):
            # Ukrainian has an apostrophe inside words; a model may know another sign for it, or none
            if "'" not in text:
                return [text]
            return [text, text.replace("'", "\u02bc"), text.replace("'", "\u2019"), text.replace("'", "")]

        def make(m, spk):
            def say(text):
                last = None
                for t in spellings(text):
                    try:
                        with torch.no_grad():
                            try:
                                audio = m.apply_tts(text=t, speaker=spk, sample_rate=48000, put_accent=True, put_yo=True)
                            except TypeError:
                                audio = m.apply_tts(text=t, speaker=spk, sample_rate=48000)
                        return np.asarray(audio, dtype=np.float32), 48000
                    except TypeError:
                        raise
                    except Exception as e:      # a sign the model does not know: the next spelling
                        last = e
                raise last
            return say

        def make_ssml(m, spk):
            def say(ssml):
                last = None
                for t in spellings(ssml):
                    try:
                        with torch.no_grad():
                            audio = m.apply_tts(ssml_text=t, speaker=spk, sample_rate=48000)
                        return np.asarray(audio, dtype=np.float32), 48000
                    except Exception as e:
                        last = e
                raise last
            return say

        for s in speakers:
            v = Voice("silero-%s-%s" % (mid, s), "Silero %s, %s" % (mid, s), licence, make(model, s))
            v.say_ssml = make_ssml(model, s)
            out.append(v)
    return out


def vosk_voices():
    if LANG != "ru":
        return []
    try:
        from vosk_tts import Model, Synth
    except Exception as e:
        log("vosk-tts not available:", e)
        return []
    model = None
    name = ""
    for name in ("vosk-model-tts-ru-0.9-multi", "vosk-model-tts-ru-0.8-multi", "vosk-model-tts-ru-0.7-multi"):
        try:
            cwd = os.getcwd()
            os.chdir(TMP)
            try:
                model = Model(model_name=name)
            finally:
                os.chdir(cwd)
            break
        except Exception as e:
            log("vosk", name, "failed:", e)
    if model is None:
        return []
    synth = Synth(model)
    cfg = getattr(model, "config", {}) or {}
    n = int(cfg.get("num_speakers") or len(cfg.get("speaker_id_map") or {}) or 5)
    log("vosk", name, "voices:", n)

    def make(sid):
        def say(text):
            audio = synth.synth_audio(text, speaker_id=sid)
            return np.asarray(audio, dtype=np.float32) / 32768.0, 22050
        return say

    return [Voice("vosk-%s-%d" % (name.split("-")[4], i), "Vosk %s, voice %d" % (name, i), "Apache-2.0 (Vosk)", make(i))
            for i in range(n)]


# ---------------------------------------------------------------- sound handling

def tidy(a, rate):
    """Trims the silence around a piece and brings it to one loudness."""
    a = np.asarray(a, dtype=np.float32).flatten()
    if a.size == 0:
        return a
    frame = max(1, int(rate * 0.01))
    n = a.size // frame
    if n == 0:
        return a
    env = np.sqrt(np.mean(a[: n * frame].reshape(n, frame) ** 2, axis=1) + 1e-12)
    thr = env.max() * 10 ** (-38 / 20)
    on = np.where(env > thr)[0]
    if on.size == 0:
        return a
    start = max(0, on[0] * frame - int(rate * 0.025))
    end = min(a.size, (on[-1] + 1) * frame + int(rate * 0.06))
    a = a[start:end].copy()
    voiced = env[on[0]: on[-1] + 1]
    rms = float(np.sqrt(np.mean(voiced[voiced > thr * 3] ** 2))) if np.any(voiced > thr * 3) else float(np.sqrt(np.mean(a ** 2)))
    a *= 0.1 / max(rms, 1e-6)            # about -20 dBFS while speaking
    peak = float(np.abs(a).max())
    if peak > 0.89:
        a *= 0.89 / peak
    fade = min(a.size // 4, int(rate * 0.008))
    if fade > 0:
        ramp = np.linspace(0.0, 1.0, fade, dtype=np.float32)
        a[:fade] *= ramp
        a[-fade:] *= ramp[::-1]
    return a


def cut(a, rate, n):
    """Splits a recorded phrase of n pieces at its n-1 longest pauses; None when it has fewer."""
    a = np.asarray(a, dtype=np.float32).flatten()
    frame = max(1, int(rate * 0.01))
    m = a.size // frame
    env = np.sqrt(np.mean(a[: m * frame].reshape(m, frame) ** 2, axis=1) + 1e-12)
    thr = env.max() * 10 ** (-32 / 20)
    loud = np.where(env > thr)[0]
    if loud.size == 0:
        return None
    runs = []
    i = loud[0]
    while i <= loud[-1]:
        if env[i] <= thr:
            j = i
            while j <= loud[-1] and env[j] <= thr:
                j += 1
            if j - i >= 4:                       # 40 ms or more of quiet
                runs.append((j - i, i, j))
            i = j
        else:
            i += 1
    if len(runs) < n - 1:
        return None
    gaps = sorted(sorted(runs, reverse=True)[: n - 1], key=lambda r: r[1])
    edges = [0] + [((i + j) // 2) * frame for _, i, j in gaps] + [a.size]
    return [a[edges[k]: edges[k + 1]] for k in range(n)]


def record(v, text, judge, tally):
    """A piece in the voice; a piece before a comma is cut out of a whole phrase when that works."""
    c = phrases.carrier(text)
    if c is not None:
        parts, idx = c
        tries = []
        if v.say_ssml is not None:
            # a clear pause after the comma makes the cut sure; the voice still knows the phrase goes on
            tries.append(lambda: v.say_ssml("<speak>" + '<break time="350ms"/> '.join(phrases.stressed(p) for p in parts) + "</speak>"))
        tries.append(lambda: v.say(phrases.stressed(" ".join(parts))))
        why = ""
        for attempt in tries:
            try:
                a, rate = attempt()
                segs = cut(a, rate, len(parts))
                if segs is None:
                    why = "no pause"
                    continue
                piece = tidy(segs[idx], rate)
                e = cer(text, judge.hear(resample(piece, rate, 16000)))
                if piece.size > rate * 0.3 and e <= 0.25:
                    tally["cut"] += 1
                    return piece, rate
                why = "heard wrong (%.2f)" % e
            except Exception as e:
                why = str(e)[:80]
        tally["alone"] += 1
        if tally["alone"] <= 3:
            log("recorded alone:", text, "-", why)
    a, rate = v.say(phrases.stressed(text))
    return tidy(a, rate), rate


def write_wav(path, a, rate):
    pcm = (np.clip(a, -1, 1) * 32767).astype("<i2")
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        w.writeframes(pcm.tobytes())


def resample(a, rate, to):
    if rate == to:
        return a
    import torch
    import torchaudio.functional as F
    return F.resample(torch.from_numpy(a), rate, to).numpy()


def opus(src_wav, dst):
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", src_wav, "-ac", "1", "-c:a", "libopus",
                    "-b:a", "32k", "-vbr", "on", "-application", "audio", dst], check=True)


# ---------------------------------------------------------------- rating

class Judge:
    def __init__(self):
        import torch
        self.mos = torch.hub.load("tarepan/SpeechMOS:v1.2.0", "utmos22_strong", trust_repo=True)
        self.mos.eval()
        from vosk import KaldiRecognizer, Model, SetLogLevel
        SetLogLevel(-1)
        cwd = os.getcwd()
        os.chdir(TMP)
        try:
            self.asr = Model(model_name="vosk-model-small-uk-v3-small" if LANG == "uk" else "vosk-model-small-ru-0.22")
        finally:
            os.chdir(cwd)
        self.Rec = KaldiRecognizer

    def rate(self, a16):
        import torch
        with torch.no_grad():
            return float(self.mos(torch.from_numpy(a16)[None, :], 16000).item())

    def hear(self, a16):
        r = self.Rec(self.asr, 16000)
        r.AcceptWaveform((np.clip(a16, -1, 1) * 32767).astype("<i2").tobytes())
        return json.loads(r.FinalResult()).get("text", "")


def plain(t):
    t = t.lower().replace("ё", "е").replace("+", "")
    return re.sub(r"[^а-яіїєґ ]", "", t).split()


def cer(said, heard):
    a = " ".join(plain(said))
    b = " ".join(plain(heard))
    d = list(range(len(b) + 1))
    for i in range(1, len(a) + 1):
        prev, d[0] = d[0], i
        for j in range(1, len(b) + 1):
            cur = d[j]
            d[j] = min(d[j] + 1, d[j - 1] + 1, prev + (a[i - 1] != b[j - 1]))
            prev = cur
    return d[len(b)] / max(1, len(a))


def ending(a16):
    """How far the pitch moves over the last voiced 0.3 s of a piece, in semitones."""
    import librosa
    f0 = librosa.yin(a16, fmin=60, fmax=400, sr=16000, frame_length=1024, hop_length=160)
    rms = librosa.feature.rms(y=a16, frame_length=1024, hop_length=160)[0]
    m = min(len(f0), len(rms))
    voiced = np.where(rms[:m] > rms.max() * 0.2)[0]
    if voiced.size < 12:
        return float("nan")
    tail = f0[voiced[voiced >= voiced[-1] - 30]]
    if tail.size < 6:
        return float("nan")
    k = max(2, tail.size // 4)
    return float(12 * np.log2(np.median(tail[-k:]) / np.median(tail[:k])))


def pitch(a16):
    import librosa
    f0 = librosa.yin(a16, fmin=60, fmax=400, sr=16000, frame_length=1024)
    rms = librosa.feature.rms(y=a16, frame_length=1024, hop_length=256)[0]
    m = min(len(f0), len(rms))
    keep = f0[:m][rms[:m] > rms.max() * 0.25]
    return float(np.median(keep)) if keep.size else 0.0


# ---------------------------------------------------------------- the work

def main():
    started = time.time()
    voices = silero_voices() + vosk_voices()
    if not voices:
        sys.exit("no voice could be loaded")
    judge = Judge()
    lines = []
    if ONLY:
        by_id = {v.cid: v for v in voices}
        missing = [c for c in ONLY.values() if c not in by_id]
        if missing:
            sys.exit("voices not found: %s" % missing)

    # 1. compare on the probe set
    for v in ([] if ONLY else voices):
        scores, errors, pitches = [], [], []
        try:
            for text in phrases.PROBE:
                a, rate = v.say(phrases.stressed(text))
                a = tidy(a, rate)
                a16 = resample(a, rate, 16000)
                scores.append(judge.rate(a16))
                heard = judge.hear(a16)
                errors.append(cer(text, heard))
                pitches.append(pitch(a16))
        except Exception as e:
            log("voice", v.cid, "failed:", e)
            v.score = 0.0
            continue
        v.score = float(np.mean(scores))
        v.cer = float(np.mean(errors))
        v.pitch = float(np.median(pitches))
        v.kind = "f" if v.pitch > 165 else "m"
        line = "%-42s %s  MOS %.2f  CER %.3f  pitch %3.0f Hz  %s" % (v.cid, v.kind, v.score, v.cer, v.pitch, v.licence)
        lines.append(line)
        log(line)

    # the small Ukrainian recogniser errs more often on short phrases than the Russian one
    good = [v for v in voices if v.score > 0 and v.cer <= (0.35 if LANG == "uk" else 0.2)]
    ranked = {k: sorted([v for v in good if v.kind == k], key=lambda v: -v.score) for k in ("f", "m")}
    with open(os.path.join(OUT, "scores.txt"), "w") as f:
        f.write("\n".join(sorted(lines, key=lambda s: -float(s.split("MOS ")[1].split()[0]))) + "\n")

    # 2. full packs of the best voices (or of the ones asked for, under their names)
    if ONLY:
        picks = [(name, by_id[cid]) for name, cid in ONLY.items()]
        for name, v in picks:
            v.kind = name[0]
    else:
        picks = [(v.cid, v) for kind in ("f", "m") for v in ranked[kind][:KEEP_PER_KIND]]
    pieces = phrases.pieces()
    chosen = {}
    for name, v in picks:
        kind = v.kind
        chosen.setdefault(kind, [])
        if True:
            d = os.path.join(OUT, "packs", name)
            os.makedirs(d, exist_ok=True)
            clips, worst = [], []
            ends = {",": [], ".": []}
            tally = {"cut": 0, "alone": 0}
            for i, text in enumerate(pieces):
                a, rate = record(v, text, judge, tally)
                ends[text[-1]].append(ending(resample(a, rate, 16000)))
                wav = os.path.join(TMP, "p.wav")
                write_wav(wav, a, rate)
                file = "p%03d.ogg" % i
                opus(wav, os.path.join(d, file))
                clips.append({"t": text, "f": file})
                a16 = resample(a, rate, 16000)
                worst.append((cer(text, judge.hear(a16)), text))
            worst.sort(reverse=True)
            index = {"voice": v.cid, "engine": v.engine, "licence": v.licence, "kind": kind,
                     "mos": round(v.score, 3), "pause_comma_ms": PAUSE_COMMA_MS, "pause_stop_ms": PAUSE_STOP_MS,
                     "clips": clips}
            json.dump(index, open(os.path.join(d, "index.json"), "w"), ensure_ascii=False, indent=1)
            size = sum(os.path.getsize(os.path.join(d, c["f"])) for c in clips)
            log("pack", name, v.cid, len(clips), "pieces,", size // 1024, "KB; hardest to recognise:",
                "; ".join("%s (%.2f)" % (t, c) for c, t in worst[:4]))
            # how the pitch moves at the end: a piece before a comma should not fall like the end of a sentence
            log("pack", name, "pitch at the end, semitones: before a comma %+.1f, before a full stop %+.1f;"
                " pieces before a comma cut out of a whole phrase: %d, recorded alone: %d" % (
                    float(np.nanmedian(ends[","])), float(np.nanmedian(ends["."])), tally["cut"], tally["alone"]))
            chosen[kind].append({"voice": v.cid, "engine": v.engine, "licence": v.licence, "mos": round(v.score, 3),
                                 "cer": round(v.cer, 3), "pitch": round(v.pitch), "size_kb": size // 1024})
    json.dump(chosen, open(os.path.join(OUT, "choice.json"), "w"), ensure_ascii=False, indent=1)

    # 3. the sample: real warnings, put together the way the app does it
    rate = 48000
    gap = np.zeros(int(rate * 1.0), dtype=np.float32)
    tone_t = np.arange(int(rate * 0.12)) / rate
    tone = (0.12 * np.sin(2 * np.pi * 660 * tone_t) * np.minimum(1, np.minimum(tone_t, tone_t[::-1]) / 0.01)).astype(np.float32)
    parts = []
    order = []
    listen = [v for _, v in picks] if ONLY else [v for kind in ("f", "m") for v in ranked[kind][:SAMPLE_PER_KIND]]
    if True:
        for v in listen:
            order.append(v.cid)
            parts += [tone, gap[: rate // 2]]
            for demo in phrases.DEMO:
                for j, text in enumerate(demo):
                    a, r = record(v, text, judge, {"cut": 0, "alone": 0})
                    parts.append(resample(a, r, rate))
                    ms = PAUSE_COMMA_MS if text.endswith(",") else PAUSE_STOP_MS
                    if j < len(demo) - 1:
                        parts.append(np.zeros(int(rate * ms / 1000), dtype=np.float32))
                parts.append(gap[: int(rate * 0.8)])
            parts.append(gap)
    if parts:
        wav = os.path.join(TMP, "samples.wav")
        write_wav(wav, np.concatenate(parts), rate)
        subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", wav, "-c:a", "libmp3lame", "-b:a", "96k",
                        os.path.join(OUT, "samples.mp3")], check=True)
    with open(os.path.join(OUT, "samples.txt"), "w") as f:
        f.write("\n".join("%d. %s" % (i + 1, c) for i, c in enumerate(order)) + "\n")
    log("sample order:", order)
    log("done in %.0f s" % (time.time() - started))


if __name__ == "__main__":
    main()
