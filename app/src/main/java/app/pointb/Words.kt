package app.pointb

/** Numbers in words, so that the voice never has to guess how a figure is read. */
object Words {
    private val RU_ONES = arrayOf("ноль", "один", "два", "три", "четыре", "пять", "шесть", "семь", "восемь", "девять",
        "десять", "одиннадцать", "двенадцать", "тринадцать", "четырнадцать", "пятнадцать", "шестнадцать",
        "семнадцать", "восемнадцать", "девятнадцать")
    private val RU_TENS = arrayOf("", "", "двадцать", "тридцать", "сорок", "пятьдесят", "шестьдесят", "семьдесят",
        "восемьдесят", "девяносто")
    private val RU_HUNDREDS = arrayOf("", "сто", "двести", "триста", "четыреста", "пятьсот", "шестьсот", "семьсот",
        "восемьсот", "девятьсот")
    private val EN_ONES = arrayOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val EN_TENS = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    private val UK_ONES = arrayOf("нуль", "один", "два", "три", "чотири", "п'ять", "шість", "сім", "вісім", "дев'ять",
        "десять", "одинадцять", "дванадцять", "тринадцять", "чотирнадцять", "п'ятнадцять", "шістнадцять",
        "сімнадцять", "вісімнадцять", "дев'ятнадцять")
    private val UK_TENS = arrayOf("", "", "двадцять", "тридцять", "сорок", "п'ятдесят", "шістдесят", "сімдесят",
        "вісімдесят", "дев'яносто")
    private val UK_HUNDREDS = arrayOf("", "сто", "двісті", "триста", "чотириста", "п'ятсот", "шістсот", "сімсот",
        "вісімсот", "дев'ятсот")

    /** 0..1999 in Ukrainian. */
    fun uk(number: Int): String {
        val n = number.coerceIn(0, 1999)
        if (n < 20) return UK_ONES[n]
        val parts = ArrayList<String>()
        if (n >= 1000) parts.add("тисяча")
        val h = n % 1000 / 100
        if (h > 0) parts.add(UK_HUNDREDS[h])
        val rest = n % 100
        if (rest in 1..19) {
            parts.add(UK_ONES[rest])
        } else if (rest >= 20) {
            parts.add(UK_TENS[rest / 10])
            if (rest % 10 > 0) parts.add(UK_ONES[rest % 10])
        }
        return parts.joinToString(" ")
    }

    /** "чотириста метрів", "один кілометр". */
    fun metersUk(m: Int): String {
        if (m == 1000) return "один кілометр"
        val form = when {
            m % 100 in 11..14 -> "метрів"
            m % 10 == 1 -> "метр"
            m % 10 in 2..4 -> "метри"
            else -> "метрів"
        }
        return uk(m) + " " + form
    }

    /** 0..1999 in Russian. */
    fun ru(number: Int): String {
        val n = number.coerceIn(0, 1999)
        if (n < 20) return RU_ONES[n]
        val parts = ArrayList<String>()
        if (n >= 1000) parts.add("тысяча")
        val h = n % 1000 / 100
        if (h > 0) parts.add(RU_HUNDREDS[h])
        val rest = n % 100
        if (rest in 1..19) {
            parts.add(RU_ONES[rest])
        } else if (rest >= 20) {
            parts.add(RU_TENS[rest / 10])
            if (rest % 10 > 0) parts.add(RU_ONES[rest % 10])
        }
        return parts.joinToString(" ")
    }

    /** 0..1999 in English. */
    fun en(number: Int): String {
        val n = number.coerceIn(0, 1999)
        if (n < 20) return EN_ONES[n]
        val parts = ArrayList<String>()
        if (n >= 1000) parts.add("one thousand")
        val h = n % 1000 / 100
        if (h > 0) parts.add(EN_ONES[h] + " hundred")
        val rest = n % 100
        if (rest in 1..19) {
            parts.add(EN_ONES[rest])
        } else if (rest >= 20) {
            parts.add(if (rest % 10 > 0) EN_TENS[rest / 10] + "-" + EN_ONES[rest % 10] else EN_TENS[rest / 10])
        }
        return parts.joinToString(" ")
    }

    /** "четыреста метров", "один километр". */
    fun metersRu(m: Int): String {
        if (m == 1000) return "один километр"
        val form = when {
            m % 100 in 11..14 -> "метров"
            m % 10 == 1 -> "метр"
            m % 10 in 2..4 -> "метра"
            else -> "метров"
        }
        return ru(m) + " " + form
    }

    fun metersEn(m: Int): String = if (m == 1000) "one kilometre" else en(m) + (if (m == 1) " metre" else " metres")
}
