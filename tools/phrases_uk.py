"""The assistant's recorded phrases in Ukrainian: the same pieces as tools/phrases.py has in Russian.

The text of a piece is exactly what the app writes (Drive.kt, Words.uk); the stress of every
word is set here by hand ("+" before the stressed vowel).
"""

STRESS = {
    # numbers (Words.uk)
    "нуль": "н+уль", "один": "од+ин", "два": "дв+а", "три": "тр+и", "чотири": "чот+ири",
    "п'ять": "п'+ять", "шість": "ш+ість", "сім": "с+ім", "вісім": "в+ісім", "дев'ять": "д+ев'ять",
    "десять": "д+есять", "одинадцять": "один+адцять", "дванадцять": "дван+адцять",
    "тринадцять": "трин+адцять", "чотирнадцять": "чотирн+адцять", "п'ятнадцять": "п'ятн+адцять",
    "шістнадцять": "шістн+адцять", "сімнадцять": "сімн+адцять", "вісімнадцять": "вісімн+адцять",
    "дев'ятнадцять": "дев'ятн+адцять",
    "двадцять": "дв+адцять", "тридцять": "тр+идцять", "сорок": "с+орок", "п'ятдесят": "п'ятдес+ят",
    "шістдесят": "шістдес+ят", "сімдесят": "сімдес+ят", "вісімдесят": "вісімдес+ят",
    "дев'яносто": "дев'ян+осто",
    "сто": "ст+о", "двісті": "дв+істі", "триста": "тр+иста", "чотириста": "чот+ириста",
    "п'ятсот": "п'ятс+от", "шістсот": "шістс+от", "сімсот": "сімс+от", "вісімсот": "вісімс+от",
    "дев'ятсот": "дев'ятс+от", "тисяча": "т+исяча",
    # units
    "метр": "м+етр", "метри": "м+етри", "метрів": "м+етрів", "кілометр": "кілом+етр",
    # the camera warnings (Drive.kt); "на", "і", "в" lean on the next word
    "камера": "к+амера", "на": "на", "і": "і", "червоний": "черв+оний", "швидкість": "шв+идкість",
    "спрямована": "спрям+ована", "в": "в", "спину": "сп+ину",
    "ви": "в+и", "їдете": "+їдете", "швидше": "шв+идше", "дозволеного": "дозв+оленого",
    "попереду": "попер+еду", "обмеження": "обм+еження",
    # the end of the route; "до" leans on the next word
    "прибули": "прибул+и", "до": "до", "місця": "м+ісця", "призначення": "призн+ачення",
}


def stressed(text):
    out = []
    for raw in text.split(" "):
        core = raw.rstrip(",.")
        tail = raw[len(core):]
        key = core.lower()
        if key not in STRESS:
            raise KeyError("no stress for '%s' in '%s'" % (core, text))
        mark = STRESS[key]
        if core[:1].isupper():
            mark = mark[0].upper() + mark[1:] if mark[0] != "+" else "+" + mark[1].upper() + mark[2:]
        out.append(mark + tail)
    return " ".join(out)


ONES = ["нуль", "один", "два", "три", "чотири", "п'ять", "шість", "сім", "вісім", "дев'ять",
        "десять", "одинадцять", "дванадцять", "тринадцять", "чотирнадцять", "п'ятнадцять",
        "шістнадцять", "сімнадцять", "вісімнадцять", "дев'ятнадцять"]
TENS = ["", "", "двадцять", "тридцять", "сорок", "п'ятдесят", "шістдесят", "сімдесят",
        "вісімдесят", "дев'яносто"]
HUNDREDS = ["", "сто", "двісті", "триста", "чотириста", "п'ятсот", "шістсот", "сімсот",
            "вісімсот", "дев'ятсот"]


def uk(number):
    n = max(0, min(1999, number))
    if n < 20:
        return ONES[n]
    parts = []
    if n >= 1000:
        parts.append("тисяча")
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


def meters_uk(m):
    if m == 1000:
        return "один кілометр"
    if 11 <= m % 100 <= 14:
        form = "метрів"
    elif m % 10 == 1:
        form = "метр"
    elif 2 <= m % 10 <= 4:
        form = "метри"
    else:
        form = "метрів"
    return uk(m) + " " + form


LIMITS = list(range(10, 125, 5))
DISTANCES = list(range(50, 1050, 50))


def pieces():
    out = []
    for n in LIMITS:
        out.append("Камера на %s і на червоний," % uk(n))
        out.append("Камера на %s," % uk(n))
    out += ["Камера на швидкість і на червоний,", "Камера на швидкість,", "Камера на червоний,"]
    for m in DISTANCES:
        out.append(meters_uk(m) + ".")
        out.append(meters_uk(m) + ",")
    out.append("спрямована в спину.")
    out.append("Ви їдете швидше дозволеного.")
    for n in LIMITS:
        out.append("Попереду камера, обмеження %s." % uk(n))
    # said at the end of the route; new pieces go last, so the files already made keep their names
    out.append("Ви прибули до місця призначення.")
    seen = set()
    unique = []
    for p in out:
        if p not in seen:
            seen.add(p)
            unique.append(p)
    return unique


def carrier(piece):
    """As in phrases.py: a piece before a comma is recorded inside a whole phrase and cut out of it."""
    if not piece.endswith(","):
        return None
    if piece.startswith("Камера на"):
        return [piece, "чотириста метрів."], 0
    return ["Камера на швидкість,", piece, "спрямована в спину."], 1


DEMO = [
    ["Камера на шістдесят,", "чотириста метрів,", "спрямована в спину."],
    ["Камера на швидкість і на червоний,", "двісті п'ятдесят метрів."],
    ["Ви їдете швидше дозволеного.", "Попереду камера, обмеження вісімдесят."],
]

PROBE = [
    "Камера на шістдесят і на червоний,", "Камера на швидкість,", "Камера на сорок,",
    "чотириста метрів.", "сімсот п'ятдесят метрів,", "один кілометр.", "спрямована в спину.",
    "Ви їдете швидше дозволеного.", "Попереду камера, обмеження вісімдесят.",
    "Камера на сто десять,", "двісті п'ятдесят метрів.", "Камера на червоний,",
    "Камера на дев'яносто п'ять,", "дев'ятсот метрів.",
]

if __name__ == "__main__":
    ps = pieces()
    for p in ps:
        print(stressed(p), "|", p)
    print(len(ps), "pieces")
