package dev.connect.app.smart

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class MoneyTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private val jan = LocalDate.of(2027, 1, 5)
    private val sent = jan.minusDays(10).atStartOfDay(zone).toInstant().toEpochMilli()
    private fun read(body: String) = readMoney(body, "Alex", sent, zone)
    private val sample = read("A/c XX1234 debited Rs 100 to Riya via UPI Ref 123456")!!

    @Test fun currency0() = assertEquals(Amount(1250, "INR"), read("Debited Rs.12.50")?.amount)
    @Test fun currency1() = assertEquals(Amount(1250, "INR"), read("Debited 12.50 Rs")?.amount)
    @Test fun currency2() = assertEquals(Amount(1250, "INR"), read("Debited INR12.50")?.amount)
    @Test fun currency3() = assertEquals(Amount(1250, "INR"), read("Debited 12.50 ₹")?.amount)
    @Test fun currency4() = assertEquals(Amount(1250, "USD"), read("Debited USD12.50")?.amount)
    @Test fun currency5() = assertEquals(Amount(1250, "USD"), read("Debited 12.50 $")?.amount)
    @Test fun currency6() = assertEquals(Amount(1250, "EUR"), read("Debited EUR12.50")?.amount)
    @Test fun currency7() = assertEquals(Amount(1250, "EUR"), read("Debited 12.50 €")?.amount)
    @Test fun currency8() = assertEquals(Amount(1250, "GBP"), read("Debited GBP12.50")?.amount)
    @Test fun currency9() = assertEquals(Amount(1250, "GBP"), read("Debited 12.50 £")?.amount)
    @Test fun currency10() = assertEquals(Amount(1250, "AED"), read("Debited AED12.50")?.amount)
    @Test fun date0() = assertEquals(jan, read("Bill Rs 500 due by 05-01-2027")?.due)
    @Test fun date1() = assertEquals(jan, read("Bill Rs 500 due by 05/01/27")?.due)
    @Test fun date2() = assertEquals(jan, read("Bill Rs 500 due by 5 Jan 2027")?.due)
    @Test fun date3() = assertEquals(jan, read("Bill Rs 500 due by 05-Jan-27")?.due)
    @Test fun date4() = assertEquals(jan, read("Bill Rs 500 due by Jan 5 2027")?.due)
    @Test fun date5() = assertEquals(jan, read("Bill Rs 500 due by 5 Jan")?.due)
    @Test fun otp() = assertNull(read("OTP for txn of Rs 500"))
    @Test fun code() = assertNull(read("One time password for card purchase $20"))
    @Test fun offer() = assertNull(read("Loan offer! Get Rs 500 credited"))
    @Test fun cashback() = assertNull(read("Cashback Rs 10 credited"))
    @Test fun decline() = assertNull(read("Card purchase USD 20 declined"))
    @Test fun failure() = assertNull(read("UPI payment failed Rs 10 debited"))
    @Test fun chat() = assertNull(read("I paid 500 for lunch"))
    @Test fun request() = assertNull(read("send me Rs 200"))
    @Test fun balance() = assertNull(read("Available balance Rs 500"))
    @Test fun limit() = assertNull(read("Credit limit INR 2000"))
    @Test fun ordinary() = assertNull(read("Paid Rs. 500 for lunch"))
    @Test fun huge() = assertNull(read("Debited INR 999999999999999999999"))
    @Test fun invalid() = assertNull(read("Debited Rs 1.999"))

    @Test fun upi() {
        val expected = MoneyText(MoneyKind.Spent, Amount(10000, "INR"), null, Channel.Upi, "Riya", "1234", null, "123456")
        assertEquals(expected, sample)
    }

    @Test fun card() {
        val payment = read("USD 1,234.56 spent at Cafe Blue on card ending 4321. Avl limit USD 200")!!
        assertEquals(Amount(123456, "USD"), payment.amount)
        assertEquals("Cafe Blue", payment.party)
        assertEquals(Channel.Card, payment.channel)
        assertEquals("4321", payment.account)
    }

    @Test fun bill() {
        val bill = read("Credit card total amount due Rs. 1,23,456.50 Minimum due Rs. 500 due on 5 Jan")!!
        assertEquals(MoneyKind.Bill, bill.kind)
        assertEquals(Amount(12345650, "INR"), bill.amount)
        assertEquals(Amount(50000, "INR"), bill.minimumDue)
        assertEquals(jan, bill.due)
    }

    @Test fun wallet() = assertEquals(Channel.Wallet, read("Wallet credited ₹40")?.channel)
    @Test fun bank() = assertEquals(Channel.Bank, read("NEFT credited INR 300")?.channel)
    @Test fun receipt() = assertEquals(MoneyKind.Received, read("UPI received ₹20 from Neha")?.kind)
    @Test fun payer() = assertEquals("Neha", read("UPI received ₹20 from Neha")?.party)
    @Test fun mandate() = assertEquals(MoneyKind.Reminder, read("UPI mandate will be debited Rs 90")?.kind)
    @Test fun emi() = assertEquals(MoneyKind.Reminder, read("EMI due on 5 Jan")?.kind)
    @Test fun collect() = assertEquals(MoneyKind.Reminder, read("Payment request for Rs 30")?.kind)
    @Test fun invalidDate() = assertNull(read("Bill due 31/02/27 Rs 20")?.due)
    @Test fun masked() = assertEquals(5000L, read("Card XX1234 INR 50 spent")?.amount?.minor)
    @Test fun statement() = assertEquals(jan, read("Bill generated on 20 Dec 2026 due 5 Jan")?.due)
    @Test fun noBalance() = assertNull(read("A/c X1234 debited. Avl bal Rs 100")?.amount)
    @Test fun noLimit() = assertNull(read("Card XX1234 charged. Credit limit USD 100")?.amount)
    @Test fun balanceFirst() = assertEquals(1000L, read("Avl bal Rs 900. Debited Rs 10")?.amount?.minor)
    @Test fun indian() = assertEquals("₹1,23,456.50", Amount(12345650, "INR").show())
    @Test fun western() = assertEquals("$123,456", Amount(12345600, "USD").show())
    @Test fun dirham() = assertEquals("AED 0.01", Amount(1, "AED").show())
    @Test fun reference() = assertTrue(sameMoney(sample, 0, sample, 700000))
    @Test fun conflicting() = assertFalse(sameMoney(sample, 0, sample.copy(reference = "B"), 0))
    @Test fun boundary() = assertTrue(sameMoney(sample, 600000, sample.copy(reference = null), 0))
    @Test fun late() = assertFalse(sameMoney(sample, 0, sample.copy(reference = null), 600001))
    @Test fun unknown() = assertFalse(sameMoney(sample, 0, sample.copy(reference = null, account = null), 0))

    @Test
    fun adviceAboutCodesDoesNotHideAPayment() {
        val text =
            "Rs.850.00 debited from A/c XX42 on 16-12-26 to Cafe Blue via UPI Ref 123456789. Never share OTP or PIN with anyone."
        val money = readMoney(text, "VM-HDFCBK", 1_797_400_000_000, java.time.ZoneId.of("Asia/Kolkata"))!!
        assertEquals(MoneyKind.Spent, money.kind)
        assertEquals(85_000L, money.amount?.minor)
        assertEquals("42", money.account)
    }

    @Test
    fun aRealLoginCodeIsStillNotAPayment() {
        assertNull(
            readMoney(
                "482016 is your OTP for a payment of Rs 850. Do not share it.",
                "VM-HDFCBK",
                1_797_400_000_000,
                java.time.ZoneId.of("Asia/Kolkata"),
            )
        )
    }
}
