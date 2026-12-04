"""Street addresses: one spelling for every source, postal codes from the national register.

Every source writes addresses its own way:

  City of Calgary      123 MACLEOD TR SE          (two-letter street-type codes)
  Address register     123 | Macleod | TRAIL | SE (Canada Post symbols, separate columns)
  OpenStreetMap        123 + Macleod Trail SE
  Overture / licences  free text, "#110 620 McKenzie Towne Dr SE", "102-2221 41 Ave NE", ...

Here they all become   123 Macleod Trail SE   +   Calgary, AB T2G 2M3
"""

import csv
import math
import re
import unicodedata
from collections import defaultdict

M_PER_DEG_LAT = 111_320.0
CELL = 0.002


def dist_m(lat1, lon1, lat2, lon2):
    dy = (lat2 - lat1) * M_PER_DEG_LAT
    dx = (lon2 - lon1) * M_PER_DEG_LAT * math.cos(math.radians((lat1 + lat2) / 2))
    return math.hypot(dx, dy)


def cell_of(lat, lon):
    return int(math.floor(lat / CELL)), int(math.floor(lon / CELL))


def neighbours(cell):
    cy, cx = cell
    for dy in (-1, 0, 1):
        for dx in (-1, 0, 1):
            yield cy + dy, cx + dx


# Full street-type word -> every abbreviation seen in the sources or typed by people.
# The first group are the City of Calgary's two-letter codes, the rest Canada Post symbols
# and everyday short forms.
TYPE_WORDS = {
    "Avenue": "av ave", "Street": "st str", "Trail": "tr trl", "Drive": "dr drv", "Road": "rd",
    "Boulevard": "bv blvd boul", "Crescent": "cr cres", "Close": "cl", "Court": "co ct crt", "Place": "pl",
    "Way": "wy", "Green": "gr grn", "Gate": "ga", "Bay": "ba", "Circle": "ci cir", "Common": "cm cmn",
    "Heights": "ht hts", "Hill": "hl", "Landing": "ld lndg", "Lane": "ln", "Link": "li",
    "Manor": "mr mnr", "Mews": "me", "Mount": "mt", "Park": "pa pk", "Parade": "pr", "Passage": "ps",
    "Path": "ph", "Point": "pt", "Rise": "ri", "Row": "ro", "Square": "sq", "Terrace": "tc terr ter",
    "View": "vw", "Villas": "vi", "Walk": "wk wlk", "Grove": "gv grv", "Gardens": "gd gdns", "Cove": "cv",
    "Plaza": "pz plz", "Highway": "hi hwy", "Alley": "al", "Cape": "ca", "Centre": "ce ctr", "Parkway": "py pky pkwy",
    "Hollow": "holw", "Ridge": "rdg", "Crossing": "xing", "Meadow": "mdw", "Vista": "vis",
    "Garden": "gn", "Island": "is", "Heath": "he", "Lookout": "lk lkout", "Maze": "mz", "Run": "rn",
    "Key": "ky", "Chase": "ch",
    "Promenade": "prom", "Mountain": "mtn", "Expressway": "expy", "Freeway": "fwy", "Route": "rte",
    "Circuit": "circt", "Extension": "exten", "Grounds": "grnds", "Harbour": "harbr", "Private": "pvt",
}
# words that are street types but have no short form
PLAIN_TYPES = (
    "Wynd Loop Bend Glen Acres Pointe Dale Burrow Bluff Downs Vale Inlet Estates Village "
    "Crest Ramp End Mall Rue Line Field Glade Knoll Moor Pines Quay Wharf Wood Dell Beach Campus"
).split()

# Canada Post symbols that are ordinary words elsewhere: used only for the register's type column
REGISTER_SYMBOLS = {
    "pass": "Passage", "cross": "Crossing", "estate": "Estates", "villge": "Village", "landng": "Landing",
}

ABBR_TO_WORD = {}
for _word, _abbrs in TYPE_WORDS.items():
    for _a in _abbrs.split():
        ABBR_TO_WORD[_a] = _word
TYPE_SET = {w.lower() for w in TYPE_WORDS} | {w.lower() for w in PLAIN_TYPES}
WORD_ABBRS = {w.lower(): a.split() for w, a in TYPE_WORDS.items()}

DIRS = {
    "nw": "NW", "ne": "NE", "sw": "SW", "se": "SE", "n": "N", "s": "S", "e": "E", "w": "W",
    "northwest": "NW", "northeast": "NE", "southwest": "SW", "southeast": "SE",
    "north": "N", "south": "S", "east": "E", "west": "W",
}
QUADRANTS = {"nw", "ne", "sw", "se", "northwest", "northeast", "southwest", "southeast"}

_ORDINAL = re.compile(r"^(\d+)(?:st|nd|rd|th)$", re.I)
_POSTAL = re.compile(r"\b([ABCEGHJ-NPRSTVXY]\d[ABCEGHJ-NPRSTV-Z])[ -]?(\d[ABCEGHJ-NPRSTV-Z]\d)\b", re.I)
_KEY_DROP = re.compile(r"[^0-9a-z]+")


def format_postal(text):
    """'t2g2m3' / 'T2G 2M3' -> 'T2G 2M3'; anything that is not a Canadian postal code -> ''."""
    m = _POSTAL.search(text or "")
    return f"{m.group(1).upper()} {m.group(2).upper()}" if m else ""


def _cap(word):
    """Capitalise a word of a street name that came in upper case."""
    if not word:
        return word
    if word[:1].isdigit():
        return word.upper() if len(word) <= 5 else word
    low = word.lower()
    if low.startswith("mc") and len(low) > 3:
        return "Mc" + low[2:].capitalize()
    if "'" in low:
        head, _, rest = low.partition("'")
        # O'Brien, D'Arcy — but Tsuut'ina
        return head.capitalize() + "'" + (rest.capitalize() if len(head) == 1 else rest)
    return low.capitalize()


def canon_street(text, expand=True):
    """Street name in the common spelling: 'MACLEOD TR SE' -> ('Macleod Trail SE', 'macleod trail se')."""
    toks = [t for t in re.split(r"[\s]+", (text or "").replace(",", " ").strip()) if t]
    if not toks:
        return "", ""
    direction = ""
    last = toks[-1].replace(".", "").lower()
    if last in DIRS and len(toks) > 1:
        direction = DIRS[last]
        toks = toks[:-1]
    elif len(toks) > 2 and toks[0].replace(".", "").lower() in QUADRANTS:
        direction = DIRS[toks[0].replace(".", "").lower()]      # "SW 17 Avenue" (rare)
        toks = toks[1:]
    words = []
    for i, tok in enumerate(toks):
        m = _ORDINAL.match(tok)
        if m:
            words.append(m.group(1))
            continue
        bare = tok.rstrip(".")
        is_last = i == len(toks) - 1
        if expand and is_last and i > 0 and bare.isalpha() and bare.lower() in ABBR_TO_WORD:
            words.append(ABBR_TO_WORD[bare.lower()])
        elif tok.isupper() or tok.islower():
            words.append(_cap(bare if is_last else tok))
        else:
            words.append(tok)
    label = " ".join(words + ([direction] if direction else []))
    # the key ignores accents: "Métis Trail" and "Metis Trail" are one street
    plain = "".join(ch for ch in unicodedata.normalize("NFKD", label) if not unicodedata.combining(ch))
    return label, _KEY_DROP.sub(" ", plain.lower()).strip()


_UNIT_WORD = r"(?:unit|suite|ste|bay|apt|apartment|office|room|rm)"
_UNIT_LEAD = re.compile(rf"^(?:#\s*|{_UNIT_WORD}\.?\s*#?\s*)([0-9a-z]{{1,6}})\s*(?:[,\-–]\s*|\s+)(?=\d)", re.I)
_UNIT_HYPHEN = re.compile(r"^([0-9]{1,5}[a-z]?)\s*[-–]\s*(?=\d+[a-z]?\s)", re.I)
_UNIT_TAIL = re.compile(rf"[,\s]+(?:#\s*|{_UNIT_WORD}\.?\s*#?\s*)([0-9a-z]{{1,6}})\s*$", re.I)
_UNIT_ONLY = re.compile(rf"^(?:#\s*|{_UNIT_WORD}\.?\s*#?\s*)([0-9a-z]{{1,6}})$", re.I)
_CIVIC = re.compile(r"^(\d{1,6})([a-z])?(?:\s+|$)", re.I)


def parse_address(text):
    """Free-text address -> {'unit', 'num', 'street', 'key'} or None when it is not 'number street'."""
    text = re.sub(r"\s{2,}", " ", (text or "").strip())
    if not text:
        return None
    unit = ""
    main = None
    segs = [s.strip() for s in text.split(",") if s.strip()]
    for i, seg in enumerate(segs):
        m = _UNIT_ONLY.match(seg)
        if m:
            unit = unit or m.group(1)
            continue
        # "302, 1220 13 Ave SW": a bare short number in front of the real address is the unit
        if main is None and not unit and re.fullmatch(r"\d{1,5}[a-z]?", seg, re.I) \
                and i + 1 < len(segs) and re.match(r"^\d+[a-z]?\s+\S", segs[i + 1], re.I):
            unit = seg
            continue
        if main is None and re.match(r"^(?:#|\d|" + _UNIT_WORD + r"\b)", seg, re.I):
            main = seg
    if main is None:
        return None
    m = _UNIT_LEAD.match(main)
    if m:
        unit, main = m.group(1), main[m.end():]
    else:
        m = _UNIT_HYPHEN.match(main)
        if m:
            unit, main = m.group(1), main[m.end():]
    m = _UNIT_TAIL.search(main)
    if m:
        unit, main = unit or m.group(1), main[:m.start()]
    m = _CIVIC.match(main)
    if not m:
        return None
    num = m.group(1) + (m.group(2) or "").upper()
    rest = _POSTAL.sub("", main[m.end():]).strip().lstrip("-\u2013\u2014 ").strip()
    if not rest or not re.search(r"[a-z0-9]", rest, re.I):
        return None
    street, key = canon_street(rest)
    if not key:
        return None
    return {"unit": unit.upper(), "num": num, "street": street, "key": key}


def split_tail(tail):
    """'Calgary, AB T2G 2M3' -> ('Calgary', 'AB', 'T2G 2M3'); every part may be missing."""
    postal = format_postal(tail)
    rest = _POSTAL.sub("", tail or "")
    parts = [p.strip() for p in rest.split(",") if p.strip()]
    prov = ""
    if parts and re.fullmatch(r"[A-Za-z]{2}", parts[-1]):
        prov = parts.pop().upper()
    return (parts[0] if parts else ""), prov, postal


def street_base(key):
    """Street key without its direction: '9 avenue se' -> '9 avenue'."""
    toks = key.split()
    return " ".join(toks[:-1]) if len(toks) > 1 and toks[-1] in DIRS else key


def tail_of(mun, prov, postal):
    """'Calgary, AB T2G 2M3' from whatever parts are known."""
    right = " ".join(x for x in (prov, postal) if x)
    return ", ".join(x for x in (mun, right) if x)


def index_text(label, tail=""):
    """Text for the full-text index: the address plus every short form of its street type,
    the town and the postal code (with and without the space)."""
    extra = []
    for tok in label.split():
        extra.extend(WORD_ABBRS.get(tok.lower(), ()))
    postal = format_postal(tail)
    if postal:
        extra.append(postal.replace(" ", ""))
    return " ".join([label, tail] + extra).strip()


def title_mun(name):
    """'ROCKY VIEW COUNTY' -> 'Rocky View County'."""
    name = (name or "").strip()
    if not name:
        return ""
    if name.isupper():
        return " ".join(_cap(w) for w in name.split())
    return name


class AddressBook:
    """All known civic addresses; answers 'what is the postal code of 123 Macleod Trail SE near here?'."""

    def __init__(self):
        self.items = []                     # [num, street, key, mun, prov, postal, lat, lon, src]
        self.by_addr = defaultdict(list)    # (num, key) -> [index]
        self.grid = defaultdict(list)       # cell -> [index]
        self.official = {}                  # street key -> spelling of the most trusted source
        self.counts = defaultdict(int)

    def learn_street(self, label, key):
        if key and key not in self.official:
            self.official[key] = label

    def street_label(self, label, key):
        return self.official.get(key, label)

    def find(self, num, key, lat, lon, max_m):
        best, best_d = None, max_m
        for idx in self.by_addr.get((num, key), ()):
            it = self.items[idx]
            d = dist_m(lat, lon, it[6], it[7])
            if d <= best_d:
                best, best_d = it, d
        return best

    def near_same_number(self, num, lat, lon, max_m):
        for nb in neighbours(cell_of(lat, lon)):
            for idx in self.grid.get(nb, ()):
                it = self.items[idx]
                if it[0] == num and dist_m(lat, lon, it[6], it[7]) <= max_m:
                    return it
        return None

    def nearest_mun(self, lat, lon, max_m=400.0):
        best, best_d = None, max_m
        for nb in neighbours(cell_of(lat, lon)):
            for idx in self.grid.get(nb, ()):
                it = self.items[idx]
                if not it[3]:
                    continue
                d = dist_m(lat, lon, it[6], it[7])
                if d < best_d:
                    best, best_d = it, d
        return (best[3], best[4]) if best else ("", "")

    def add(self, num, street, key, mun, prov, postal, lat, lon, src):
        idx = len(self.items)
        self.items.append([num, street, key, mun, prov, postal, lat, lon, src])
        self.by_addr[(num, key)].append(idx)
        self.grid[cell_of(lat, lon)].append(idx)
        self.counts[src] += 1
        return idx

    def add_unless_known(self, num, street, key, mun, prov, postal, lat, lon, src):
        """Add an address from a secondary source; fill gaps of the matching one when it exists."""
        # The same number on the same street is the same address: its points (parcel, building,
        # several buildings of one complex) can be far apart. Towns with a street of the same
        # name are much farther from each other than this.
        hit = self.find(num, key, lat, lon, 2000.0) or self.near_same_number(num, lat, lon, 20.0)
        if hit is not None:
            if postal and not hit[5]:
                hit[5] = postal
            if mun and not hit[3]:
                hit[3], hit[4] = mun, prov or hit[4]
            return False
        if not mun:
            mun, prov2 = self.nearest_mun(lat, lon)
            prov = prov or prov2
        self.add(num, self.street_label(street, key), key, mun, prov, postal, lat, lon, src)
        return True

    def rows(self):
        """(label, tail, lat, lon), sorted by label."""
        out = [(f"{it[0]} {it[1]}", tail_of(it[3], it[4], it[5]), it[6], it[7]) for it in self.items]
        out.sort(key=lambda r: (r[0], r[1]))
        return out


def read_register(path, bbox, book, stats):
    """Addresses extracted by fetch_nar.py: civic,suffix,street,type,dir,mun,prov,postal,lat,lon,units.

    Street names already known to the book (from the map) win over the register's spelling,
    so an address reads exactly like the street label on the map."""
    groups = defaultdict(list)
    with open(path, encoding="utf-8", newline="") as fh:
        for r in csv.DictReader(fh):
            try:
                lat, lon = float(r["lat"]), float(r["lon"])
            except (ValueError, KeyError):
                continue
            if not bbox.has(lat, lon):
                continue
            typ = (r.get("type") or "").strip()
            name = (r.get("street") or "").strip()
            if name.isupper() and not name.isdigit():
                name = " ".join(_cap(w) for w in name.split())
            direction = (r.get("dir") or "").strip().upper()
            # the type symbol spelled out; when two readings are possible, the one the map uses
            words = [REGISTER_SYMBOLS.get(typ.lower()) or ABBR_TO_WORD.get(typ.lower()) or typ.capitalize()]
            if typ and typ.capitalize() not in words:
                words.append(typ.capitalize())
            street, key = "", ""
            for word in words:
                street, key = canon_street(" ".join(x for x in (name, word, direction) if x), expand=False)
                if key in book.official:
                    break
            else:
                street, key = canon_street(" ".join(x for x in (name, words[0], direction) if x), expand=False)
            if not key:
                continue
            street = book.street_label(street, key)
            num = (r.get("civic") or "").strip() + (r.get("suffix") or "").strip().upper()
            if not num:
                continue
            mun = title_mun(r.get("mun"))
            groups[(num, key, mun)].append(
                (street, (r.get("prov") or "AB").strip() or "AB", format_postal(r.get("postal")), lat, lon))
            stats["nar_rows"] += 1
    for (num, key, mun), members in groups.items():
        book.learn_street(members[0][0], key)
        clat = sum(m[3] for m in members) / len(members)
        clon = sum(m[4] for m in members) / len(members)
        members.sort(key=lambda m: (m[3] - clat) ** 2 + (m[4] - clon) ** 2)
        kept = []
        for m in members:
            # one civic address spread over a complex of buildings is one entry (its middle one);
            # the same number on the same street name far away is a different place
            if any(dist_m(m[3], m[4], k[3], k[4]) <= 2000.0 for k in kept):
                continue
            kept.append(m)
            postal = m[2] or next((x[2] for x in members if x[2]), "")
            book.add(num, m[0], key, mun, m[1], postal, m[3], m[4], "nar")
    stats["nar_addresses"] = book.counts["nar"]
    stats["nar_with_postal"] = sum(1 for it in book.items if it[5])
