package app.chirl.smart

import java.util.Locale

enum class LineKind { Mobile, Fixed, Free, Unknown }

/** Where a number is from, and which kind it is when its digits say so. */
data class Origin(val country: String, val code: String, val kind: LineKind)

/** Calling codes that belong to one country, by its two letters. */
private val CODES =
    ("20EG 27ZA 30GR 31NL 32BE 33FR 34ES 36HU 39IT 40RO 41CH 43AT 44GB 45DK 46SE 47NO 48PL 49DE 51PE 52MX 53CU 54AR " +
            "55BR 56CL 57CO 58VE 60MY 61AU 62ID 63PH 64NZ 65SG 66TH 81JP 82KR 84VN 86CN 90TR 91IN 92PK 93AF 94LK 95MM " +
            "98IR 212MA 213DZ 216TN 218LY 220GM 221SN 233GH 234NG 249SD 250RW 251ET 254KE 255TZ 256UG 260ZM 263ZW " +
            "351PT 352LU 353IE 354IS 355AL 356MT 357CY 358FI 359BG 370LT 371LV 372EE 380UA 381RS 385HR 386SI 420CZ " +
            "421SK 852HK 853MO 855KH 856LA 880BD 886TW 960MV 961LB 962JO 963SY 964IQ 965KW 966SA 967YE 968OM 971AE " +
            "972IL 973BH 974QA 975BT 976MN 977NP 992TJ 994AZ 995GE 996KG 998UZ")
        .split(' ')
        .associate { it.dropLast(2) to it.takeLast(2) }

// Indian mobile numbers start with 6 to 9. A few of those belong to the landlines of two cities.
private val INDIA_MOBILE = Regex("""[6-9]\d{9}""")
private val INDIA_CITY = Regex("""(?:80[2346]|79[2346])\d{7}""")
private val INDIA_FIXED = Regex("""[1-5]\d{9}""")
// The same codes in the United States and in Canada.
private val AMERICA_FREE = Regex("""8(?:00|33|44|55|66|77|88)\d{7}""")

/** Reads a number written with its country, such as +91 98... Null when it does not have one. */
fun originOf(number: String): Origin? {
    if (!number.startsWith('+')) return null
    val digits = number.filter(Char::isDigit)
    if (digits.length !in 8..15) return null
    if (digits.startsWith('1')) {
        if (digits.length != 11) return null
        return Origin("US or Canada", "1", if (AMERICA_FREE.matches(digits.drop(1))) LineKind.Free else LineKind.Unknown)
    }
    val code = (3 downTo 2).map(digits::take).firstOrNull { it in CODES } ?: return null
    val rest = digits.drop(code.length)
    val kind =
        when {
            code != "91" -> LineKind.Unknown
            INDIA_CITY.matches(rest) || INDIA_FIXED.matches(rest) -> LineKind.Fixed
            INDIA_MOBILE.matches(rest) -> LineKind.Mobile
            rest.startsWith("1800") -> LineKind.Free
            else -> LineKind.Unknown
        }
    return Origin(Locale.Builder().setRegion(CODES.getValue(code)).build().getDisplayCountry(Locale.ENGLISH), code, kind)
}

/** "India, mobile". */
fun originWords(origin: Origin?): String? =
    when (origin?.kind) {
        null -> null
        LineKind.Mobile -> origin.country + ", mobile"
        LineKind.Fixed -> origin.country + ", landline"
        LineKind.Free -> origin.country + ", toll-free"
        LineKind.Unknown -> origin.country
    }

/**
 * Whether a text can reach this number, as far as its digits say. Names and short codes cannot get
 * one, and a landline or a toll-free number would only cost money.
 */
fun takesTexts(number: String): Boolean {
    val kind = originOf(number)?.kind
    return !isService(number) && number.count(Char::isDigit) >= 7 && kind != LineKind.Fixed && kind != LineKind.Free
}
