"""The phrases of the voice assistant that are recorded in advance.

Every phrase the app says about cameras and speed is put together from these pieces. The text
of a piece is exactly what the app writes (Drive.kt, Words.kt); the app finds the pieces that
make up a phrase by that text. The stress of every word is set here by hand ("+" before the
stressed vowel), so the recording never guesses it.
"""

# ---------------------------------------------------------------- words with their stress

STRESS = {
    # numbers (Words.ru)
    "ноль": "н+оль", "один": "од+ин", "два": "дв+а", "три": "тр+и", "четыре": "чет+ыре",
    "пять": "п+ять", "шесть": "ш+есть", "семь": "с+емь", "восемь": "в+осемь", "девять": "д+евять",
    "десять": "д+есять", "одиннадцать": "од+иннадцать", "двенадцать": "двен+адцать",
    "тринадцать": "трин+адцать", "четырнадцать": "чет+ырнадцать", "пятнадцать": "пятн+адцать",
    "шестнадцать": "шестн+адцать", "семнадцать": "семн+адцать", "восемнадцать": "восемн+адцать",
    "девятнадцать": "девятн+адцать",
    "двадцать": "дв+адцать", "тридцать": "тр+идцать", "сорок": "с+орок", "пятьдесят": "пятьдес+ят",
    "шестьдесят": "шестьдес+ят", "семьдесят": "с+емьдесят", "восемьдесят": "в+осемьдесят",
    "девяносто": "девян+осто",
    "сто": "ст+о", "двести": "дв+ести", "триста": "тр+иста", "четыреста": "чет+ыреста",
    "пятьсот": "пятьс+от", "шестьсот": "шестьс+от", "семьсот": "семьс+от", "восемьсот": "восемьс+от",
    "девятьсот": "девятьс+от", "тысяча": "т+ысяча",
    # units
    "метр": "м+етр", "метра": "м+етра", "метров": "м+етров", "километр": "килом+етр",
    # the camera warnings (Drive.kt)
    # "на", "и", "в" lean on the next word and have no stress of their own
    "камера": "к+амера", "на": "на", "и": "и", "красный": "кр+асный", "скорость": "ск+орость",
    "направлена": "напр+авлена", "в": "в", "спину": "сп+ину",
    "вы": "в+ы", "едете": "+едете", "быстрее": "быстр+ее", "разрешённого": "разреш+ённого",
    "впереди": "вперед+и", "ограничение": "огранич+ение",
    # the end of the route; "у" leans on the next word
    "у": "у", "места": "м+еста", "назначения": "назнач+ения",
}


def stressed(text):
    """The text with the stress of every word marked: "Камера на сорок," -> "К+амера н+а с+орок,"."""
    out = []
    for raw in text.split(" "):
        core = raw.rstrip(",.")
        tail = raw[len(core):]
        key = core.lower()
        if key not in STRESS:
            raise KeyError("no stress for '%s' in '%s'" % (core, text))
        mark = STRESS[key]
        if core[:1].isupper():
            # keep the capital letter; "+" may come first
            mark = mark[0].upper() + mark[1:] if mark[0] != "+" else "+" + mark[1].upper() + mark[2:]
        out.append(mark + tail)
    return " ".join(out)


# ---------------------------------------------------------------- numbers, as Words.kt says them

ONES = ["ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
        "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать",
        "шестнадцать", "семнадцать", "восемнадцать", "девятнадцать"]
TENS = ["", "", "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят",
        "восемьдесят", "девяносто"]
HUNDREDS = ["", "сто", "двести", "триста", "четыреста", "пятьсот", "шестьсот", "семьсот",
            "восемьсот", "девятьсот"]


def ru(number):
    n = max(0, min(1999, number))
    if n < 20:
        return ONES[n]
    parts = []
    if n >= 1000:
        parts.append("тысяча")
    h = n % 1000 // 100
    if h > 0:
        parts.append(HUNDREDS[h])
    rest = n % 100
    if 1 <= rest <= 19:
        parts.append(ONES[rest])
    elif rest >= 20:
        parts.append(TENS[rest // 10])
        if rest % 10 > 0:
            parts.append(ONES[rest % 10])
    return " ".join(parts)


def meters_ru(m):
    if m == 1000:
        return "один километр"
    if 11 <= m % 100 <= 14:
        form = "метров"
    elif m % 10 == 1:
        form = "метр"
    elif 2 <= m % 10 <= 4:
        form = "метра"
    else:
        form = "метров"
    return ru(m) + " " + form


# ---------------------------------------------------------------- the pieces

LIMITS = list(range(10, 125, 5))          # km/h that a camera or a road may have
DISTANCES = list(range(50, 1050, 50))    # Drive.cameraPhrase rounds to 50 m, 50..1000


def pieces():
    """Every piece once, in a fixed order (the order gives the file names)."""
    out = []
    for n in LIMITS:
        out.append("Камера на %s и на красный," % ru(n))
        out.append("Камера на %s," % ru(n))
    out += ["Камера на скорость и на красный,", "Камера на скорость,", "Камера на красный,"]
    for m in DISTANCES:
        out.append(meters_ru(m) + ".")
        out.append(meters_ru(m) + ",")
    out.append("направлена в спину.")
    out.append("Вы едете быстрее разрешённого.")
    for n in LIMITS:
        out.append("Впереди камера, ограничение %s." % ru(n))
    # said at the end of the route; new pieces go last, so the files already made keep their names
    out.append("Вы у места назначения.")
    seen = set()
    unique = []
    for p in out:
        if p not in seen:
            seen.add(p)
            unique.append(p)
    return unique


def carrier(piece):
    """
    A piece that ends with a comma is followed by more in the app, so it is recorded inside a
    whole phrase and cut out of it: its voice then stays up at the comma instead of falling as
    at the end of a sentence. Returns (the pieces of that phrase, which one is this) or None.
    """
    if not piece.endswith(","):
        return None
    if piece.startswith("Камера на"):
        return [piece, "четыреста метров."], 0
    return ["Камера на скорость,", piece, "направлена в спину."], 1


# A few phrases as the app puts them together: for comparing voices, and for the sample to listen to.
DEMO = [
    ["Камера на шестьдесят,", "четыреста метров,", "направлена в спину."],
    ["Камера на скорость и на красный,", "двести пятьдесят метров."],
    ["Вы едете быстрее разрешённого.", "Впереди камера, ограничение восемьдесят."],
]

# Pieces that cover most of the words: the voices are compared on these.
PROBE = [
    "Камера на шестьдесят и на красный,", "Камера на скорость,", "Камера на сорок,",
    "четыреста метров.", "семьсот пятьдесят метров,", "один километр.", "направлена в спину.",
    "Вы едете быстрее разрешённого.", "Впереди камера, ограничение восемьдесят.",
    "Камера на сто десять,", "двести пятьдесят метров.", "Камера на красный,",
    "Камера на девяносто пять,", "девятьсот метров.",
]

if __name__ == "__main__":
    ps = pieces()
    for p in ps:
        print(stressed(p), "|", p)
    print(len(ps), "pieces")
