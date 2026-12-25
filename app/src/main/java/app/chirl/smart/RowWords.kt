package app.chirl.smart

/** A payment in one line: "₹1,240 spent at Green Leaf Grocers". Null when the text is clearer. */
fun moneyLine(money: MoneyText): String? {
    val sum = money.amount?.show() ?: return null
    return when (money.kind) {
        MoneyKind.Spent -> listOfNotNull("$sum spent", money.party?.let { "at $it" }).joinToString(" ")
        MoneyKind.Received -> listOfNotNull("$sum received", money.party?.let { "from $it" }).joinToString(" ")
        MoneyKind.Bill -> "Your bill of $sum is ready"
        MoneyKind.Reminder -> null
    }
}

/** "482 913 is your login code". */
fun codeLine(code: Code, body: String): String {
    val what = codePurpose(body)?.substringBefore(" ₹")?.lowercase()
    return listOfNotNull(code.spaced, "is your", what, "code").joinToString(" ")
}
