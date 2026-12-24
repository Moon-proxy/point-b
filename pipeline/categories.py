"""Category model shared by every data source.

Each place ends up in one *group*. A group carries the Russian label shown in
the app, a dot colour, a base rank (higher = shown earlier / at lower zoom) and
search keywords in Russian, English and Ukrainian.
"""

# id: (label_ru, colour, base_rank, keywords)
GROUPS = {
    "transit": ("Станция", "#c92a2a", 9, "станция вокзал ctrain lrt метро трамвай station станція вокзал зупинка"),
    "area": ("Район", "#343a40", 8, "район квартал community neighbourhood район квартал"),
    "hospital": ("Больница", "#e03131", 8, "больница госпиталь скорая hospital emergency лікарня шпиталь швидка"),
    "mall": ("Торговый центр", "#1c7ed6", 7, "торговый центр тц молл mall торговий центр трц"),
    "park": ("Парк", "#2b8a3e", 7, "парк сквер сад park garden сквер сад"),
    "street": ("Улица", "#343a40", 7, "улица street вулиця"),
    "grocery": ("Продукты", "#2f9e44", 6, "продукты супермаркет гастроном еда grocery supermarket продукти їжа крамниця"),
    "pharmacy": ("Аптека", "#e03131", 6, "аптека лекарства pharmacy drugstore ліки"),
    "fuel": ("АЗС", "#f08c00", 6, "азс заправка бензин топливо gas station fuel заправка пальне бензин"),
    "hotel": ("Отель", "#5f3dc4", 6, "отель гостиница мотель хостел hotel motel готель"),
    "food": ("Ресторан", "#e8590c", 5, "ресторан еда поесть restaurant food їжа поїсти"),
    "fastfood": ("Фастфуд", "#e8590c", 5, "фастфуд бургер пицца еда поесть fast food їжа поїсти піца"),
    "cafe": ("Кафе", "#b5651d", 5, "кафе кофе кофейня coffee cafe кава кав'ярня"),
    "health": ("Медицина", "#e03131", 5, "клиника врач доктор стоматолог ветеринар medical clinic doctor dentist клініка лікар стоматолог ветеринар"),
    "bank": ("Банк", "#0b7285", 5, "банк bank"),
    "edu": ("Образование", "#5c7cfa", 5, "школа университет колледж детский сад библиотека school university library школа університет коледж дитячий садок бібліотека освіта"),
    "gov": ("Госучреждение", "#495057", 5, "почта полиция мэрия суд post office police government пошта поліція мерія суд"),
    "fun": ("Досуг", "#ae3ec9", 5, "кино театр музей развлечения cinema theatre museum кіно розваги дозвілля"),
    "bar": ("Бар", "#9c36b5", 4, "бар паб пиво клуб pub bar пиво"),
    "shop": ("Магазин", "#1c7ed6", 4, "магазин shop store крамниця"),
    "auto": ("Авто", "#495057", 4, "автосервис шиномонтаж автомойка автосалон car repair tire wash автосервіс шиномонтаж автомийка автосалон"),
    "sport": ("Спорт", "#2b8a3e", 4, "спортзал фитнес бассейн каток gym fitness pool спортзал фітнес басейн ковзанка"),
    "charging": ("Зарядка ЭМ", "#f08c00", 4, "зарядка электромобиль ev charging зарядка електромобіль"),
    "beauty": ("Красота", "#d6336c", 3, "парикмахерская салон красота барбершоп маникюр hair salon barber nails spa перукарня краса манікюр"),
    "atm": ("Банкомат", "#0b7285", 3, "банкомат atm"),
    "religion": ("Храм", "#868e96", 3, "церковь храм мечеть church церква"),
    "toilets": ("Туалет", "#868e96", 3, "туалет wc toilet"),
    "service": ("Услуги", "#868e96", 2, "услуги service послуги"),
    "office": ("Офис", "#868e96", 2, "офис office офіс"),
    "other": ("Место", "#868e96", 1, ""),
}

# Groups that are search-only: never drawn as dots on the map.
SEARCH_ONLY = {"street", "area"}

# ---------------------------------------------------------------- OSM -------

OSM_AMENITY = {
    "restaurant": "food", "fast_food": "fastfood", "food_court": "fastfood",
    "cafe": "cafe", "ice_cream": "cafe",
    "bar": "bar", "pub": "bar", "nightclub": "bar", "biergarten": "bar",
    "pharmacy": "pharmacy", "hospital": "hospital",
    "clinic": "health", "doctors": "health", "dentist": "health", "veterinary": "health",
    "fuel": "fuel", "charging_station": "charging",
    "bank": "bank", "atm": "atm", "bureau_de_change": "bank",
    "car_wash": "auto", "car_rental": "auto", "vehicle_inspection": "auto",
    "school": "edu", "university": "edu", "college": "edu", "kindergarten": "edu",
    "library": "edu", "language_school": "edu", "driving_school": "edu",
    "music_school": "edu", "childcare": "edu",
    "post_office": "gov", "police": "gov", "fire_station": "gov", "townhall": "gov",
    "courthouse": "gov", "community_centre": "gov", "embassy": "gov", "social_facility": "gov",
    "cinema": "fun", "theatre": "fun", "arts_centre": "fun", "casino": "fun",
    "events_venue": "fun", "planetarium": "fun",
    "place_of_worship": "religion", "toilets": "toilets", "marketplace": "grocery",
    "bus_station": "transit", "ferry_terminal": "transit",
}

OSM_SHOP = {
    "supermarket": "grocery", "convenience": "grocery", "greengrocer": "grocery",
    "butcher": "grocery", "bakery": "grocery", "deli": "grocery", "seafood": "grocery",
    "alcohol": "grocery", "wine": "grocery", "beverages": "grocery", "cheese": "grocery",
    "health_food": "grocery", "confectionery": "grocery", "pastry": "grocery", "farm": "grocery",
    "mall": "mall",
    "hairdresser": "beauty", "beauty": "beauty", "cosmetics": "beauty", "massage": "beauty",
    "tattoo": "beauty", "perfumery": "beauty",
    "car": "auto", "car_repair": "auto", "car_parts": "auto", "tyres": "auto", "motorcycle": "auto",
    "chemist": "pharmacy",
    "optician": "health", "medical_supply": "health", "hearing_aids": "health",
    "laundry": "service", "dry_cleaning": "service", "travel_agency": "service",
    "funeral_directors": "service", "copyshop": "service", "tailor": "service",
    "locksmith": "service", "storage_rental": "service",
}

OSM_TOURISM = {
    "hotel": "hotel", "motel": "hotel", "hostel": "hotel", "guest_house": "hotel", "apartment": "hotel",
    "museum": "fun", "gallery": "fun", "zoo": "fun", "theme_park": "fun", "aquarium": "fun",
    "attraction": "fun",
}

OSM_LEISURE = {
    "park": "park", "garden": "park", "nature_reserve": "park", "dog_park": "park",
    "fitness_centre": "sport", "sports_centre": "sport", "swimming_pool": "sport",
    "stadium": "sport", "ice_rink": "sport", "golf_course": "sport",
    "bowling_alley": "fun", "amusement_arcade": "fun", "escape_game": "fun",
}

# amenity values that are useful even without a name tag
NAMELESS_OK = {"atm", "fuel", "toilets", "charging_station", "pharmacy", "bank"}


def osm_group(tags):
    """Return (group, 'key=value') for an OSM object or None when it is not a place."""
    v = tags.get("amenity")
    if v in OSM_AMENITY:
        return OSM_AMENITY[v], "amenity=" + v
    v = tags.get("shop")
    if v and v not in ("vacant", "no"):
        return OSM_SHOP.get(v, "shop"), "shop=" + v
    v = tags.get("tourism")
    if v in OSM_TOURISM:
        return OSM_TOURISM[v], "tourism=" + v
    v = tags.get("leisure")
    if v in OSM_LEISURE:
        return OSM_LEISURE[v], "leisure=" + v
    v = tags.get("healthcare")
    if v:
        return ("hospital" if v == "hospital" else "health"), "healthcare=" + v
    v = tags.get("railway")
    if v in ("station", "halt", "tram_stop"):
        return "transit", "railway=" + v
    if tags.get("public_transport") == "station":
        return "transit", "public_transport=station"
    v = tags.get("aeroway")
    if v in ("aerodrome", "terminal"):
        return "transit", "aeroway=" + v
    v = tags.get("office")
    if v and v != "no":
        return ("gov" if v == "government" else "office"), "office=" + v
    v = tags.get("craft")
    if v and v != "no":
        return "service", "craft=" + v
    return None


# ------------------------------------------------------------ Overture ------

# (needle, group) — first match wins, so order from specific to generic.
# The category is normalised to " word word word " first; a needle with
# surrounding spaces therefore matches whole words only ("bar" must not catch
# "barber", "pub" must not catch "public", "atm" must not catch "treatment").
OVERTURE_RULES = [
    (" parking", "other"),
    (" pharmacy ", "pharmacy"), (" drugstore ", "pharmacy"),
    (" hospital ", "hospital"),
    (" gas station ", "fuel"), (" fuel ", "fuel"), (" ev charging ", "charging"),
    (" supermarket ", "grocery"), (" grocery ", "grocery"), (" convenience store ", "grocery"),
    (" liquor ", "grocery"), (" bakery ", "grocery"), (" butcher ", "grocery"),
    (" farmers market ", "grocery"), (" deli ", "grocery"),
    (" shopping center ", "mall"), (" shopping mall ", "mall"),
    (" coffee ", "cafe"), (" cafe ", "cafe"), (" tea ", "cafe"), (" ice cream ", "cafe"),
    (" dessert", "cafe"), (" donut", "cafe"), (" bubble tea ", "cafe"),
    (" fast food ", "fastfood"), (" burger ", "fastfood"), (" pizza ", "fastfood"),
    (" sandwich ", "fastfood"), (" food truck ", "fastfood"),
    (" bar ", "bar"), (" pub ", "bar"), (" brewery ", "bar"), (" nightlife ", "bar"),
    (" lounge ", "bar"), (" night club ", "bar"), (" nightclub ", "bar"),
    (" restaurant ", "food"), (" eat and drink ", "food"), (" food ", "food"), (" diner ", "food"),
    (" steakhouse ", "food"), (" bbq ", "food"), (" bistro ", "food"),
    (" atm ", "atm"), (" atms ", "atm"), (" bank ", "bank"), (" banks ", "bank"), (" credit union ", "bank"),
    (" hotel ", "hotel"), (" motel ", "hotel"), (" lodging ", "hotel"), (" accommodation ", "hotel"),
    (" hostel ", "hotel"), (" bed and breakfast ", "hotel"), (" resort ", "hotel"), (" inn ", "hotel"),
    (" auto ", "auto"), (" automotive ", "auto"), (" car ", "auto"), (" tire ", "auto"),
    (" tires ", "auto"), (" motorcycle ", "auto"), (" towing ", "auto"), (" truck ", "auto"),
    (" hair ", "beauty"), (" barber", "beauty"), (" beauty ", "beauty"), (" nail ", "beauty"),
    (" spa ", "beauty"), (" spas ", "beauty"), (" tattoo", "beauty"), (" massage ", "beauty"),
    (" salon ", "beauty"),
    # generic retail comes before sport / park / health so that "sporting goods store",
    # "home and garden store" or "health food store" stay shops
    (" shop ", "shop"), (" shopping ", "shop"), (" store ", "shop"), (" stores ", "shop"),
    (" retail ", "shop"), (" boutique ", "shop"), (" market ", "shop"), (" dealer ", "shop"),
    (" sporting goods ", "shop"), (" clothing ", "shop"), (" furniture ", "shop"),
    (" electronics ", "shop"), (" jewelry ", "shop"), (" florist ", "shop"), (" bookstore ", "shop"),
    (" hardware ", "shop"), (" home and garden ", "shop"), (" mattress ", "shop"),
    (" appliance", "shop"), (" shoe", "shop"), (" fashion ", "shop"), (" thrift ", "shop"),
    (" gift ", "shop"), (" toy ", "shop"), (" toys ", "shop"), (" pet ", "shop"),
    (" garden center ", "shop"), (" nursery ", "shop"),
    (" dentist", "health"), (" doctor", "health"), (" clinic", "health"), (" medical ", "health"),
    (" health ", "health"), (" veterinar", "health"), (" optometrist", "health"),
    (" chiropractor", "health"), (" physical therapy ", "health"), (" counseling ", "health"),
    (" physician", "health"), (" dental ", "health"), (" orthodontist", "health"),
    (" school", "edu"), (" college", "edu"), (" university ", "edu"), (" education", "edu"),
    (" library ", "edu"), (" preschool ", "edu"), (" day care ", "edu"), (" tutoring ", "edu"),
    (" gym ", "sport"), (" gyms ", "sport"), (" fitness ", "sport"), (" sport", "sport"), (" yoga ", "sport"),
    (" swimming ", "sport"), (" golf ", "sport"), (" martial arts ", "sport"), (" stadium", "sport"),
    (" park ", "park"), (" parks ", "park"), (" playground ", "park"), (" dog park ", "park"),
    (" botanical garden ", "park"),
    (" church", "religion"), (" mosque ", "religion"), (" temple ", "religion"),
    (" religious ", "religion"), (" synagogue ", "religion"),
    (" museum", "fun"), (" theater", "fun"), (" theatre", "fun"), (" cinema ", "fun"),
    (" arts and entertainment ", "fun"), (" entertainment ", "fun"), (" casino ", "fun"),
    (" bowling ", "fun"), (" zoo ", "fun"), (" attraction", "fun"), (" gallery ", "fun"),
    (" arcade ", "fun"), (" amusement ", "fun"),
    (" post office ", "gov"), (" police ", "gov"), (" fire department ", "gov"), (" government ", "gov"),
    (" public service ", "gov"), (" community center ", "gov"), (" courthouse ", "gov"),
    (" train station ", "transit"), (" light rail ", "transit"), (" airport ", "transit"),
    (" real estate ", "office"), (" lawyer", "office"), (" legal ", "office"), (" accountant", "office"),
    (" insurance ", "office"), (" financial ", "office"), (" professional services ", "office"),
    (" office ", "office"), (" agency ", "office"), (" consultant", "office"),
    (" service ", "service"), (" services ", "service"), (" contractor", "service"), (" repair ", "service"),
    (" cleaning ", "service"), (" laundry ", "service"), (" storage ", "service"),
    (" plumb", "service"), (" electrician", "service"), (" construction ", "service"),
]

_NON_WORD = __import__("re").compile(r"[^a-z0-9]+")


def overture_group(category):
    if not category:
        return "other"
    c = " " + _NON_WORD.sub(" ", category.lower()).strip() + " "
    for needle, grp in OVERTURE_RULES:
        if needle in c:
            return grp
    return "other"


# ------------------------------------------------------- City licences ------

LICENCE_RULES = [
    ("food service", "food"), ("restaurant", "food"), ("caterer", "food"),
    ("alcohol beverage sales (drinking", "bar"), ("alcohol beverage sales (liquor store", "grocery"),
    ("liquor store", "grocery"), ("alcohol beverage sales", "food"),
    ("cannabis", "shop"), ("tobacco", "shop"), ("pawn", "shop"), ("second hand", "shop"),
    ("retail dealer", "shop"),
    ("massage", "beauty"), ("personal service", "beauty"), ("body rub", "beauty"),
    ("motor vehicle", "auto"), ("auto", "auto"), ("fuel sales", "fuel"), ("car wash", "auto"),
    ("lodging", "hotel"), ("hotel", "hotel"), ("short term rental", "other"),
    ("entertainment", "fun"), ("amusement", "fun"), ("cinema", "fun"), ("billiard", "fun"),
    ("fitness", "sport"),
    ("day care", "edu"), ("child care", "edu"), ("school", "edu"),
    ("financial", "bank"), ("payday", "bank"),
    ("contractor", "service"), ("cleaning", "service"), ("locksmith", "service"),
    ("apartment building operator", "office"),
    ("wholesaler", "service"), ("manufacturer", "service"), ("distribution", "service"),
]


def licence_group(licence_types):
    if not licence_types:
        return "other"
    c = licence_types.lower()
    for needle, grp in LICENCE_RULES:
        if needle in c:
            return grp
    return "service"
