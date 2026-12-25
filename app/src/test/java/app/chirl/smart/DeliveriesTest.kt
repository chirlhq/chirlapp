package app.chirl.smart

import app.chirl.Interaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

/** Samples are written by hand. None come from real messages or real shops. */
class DeliveriesTest {
    private fun stage(text: String) = readDelivery(text, "JM-SHOPIX-S")?.stage

    // 18 Dec 2026, 10:00 in India.
    private val sent = LocalDate.of(2026, 12, 18).atTime(10, 0).toInstant(ZoneOffset.ofHoursMinutes(5, 30)).toEpochMilli()
    private val india = java.time.ZoneId.of("Asia/Kolkata")

    private fun read(text: String) = readDelivery(text, "JM-SHOPIX-S", sent, india)!!

    @Test
    fun saysWhereAParcelIs() {
        assertEquals(Stage.Shipped, stage("Your order for Blue Running Shoes has been shipped. Track: shopix.in/t/88"))
        assertEquals(Stage.Shipped, stage("Dispatched: your Shopix package is on its way"))
        assertEquals(Stage.OutForDelivery, stage("Out for delivery: Blue Running Shoes will reach you today. Share OTP 4410 with the agent"))
        assertEquals(Stage.OutForDelivery, stage("Your order for Desk Lamp will be delivered today by 6 PM"))
        assertEquals(Stage.Delivered, stage("Delivered: your package was handed over to you at 2:14 PM."))
        assertEquals(Stage.Missed, stage("We tried to deliver your package today but could not reach you. We will try again tomorrow."))
    }

    @Test
    fun ignoresTextsThatOnlyMentionDelivery() {
        assertNull(stage("Free delivery on orders above Rs 499! Shop now"))
        assertNull(stage("Rs.2,499.00 debited from A/c XX1234 to SHOPIX"))
        assertNull(stage("Your delivery code for Foodie is 3391"))
    }

    @Test
    fun findsTheItemAndTheOrder() {
        val shipped = read("Your order for Blue Running Shoes has been shipped. Order ID OD4471829. Track: shopix.in/t/88")
        assertEquals("Blue Running Shoes", shipped.item)
        assertEquals("OD4471829", shipped.order)
        assertEquals("Blue Running Shoes", read("Out for delivery: Blue Running Shoes will reach you today.").item)
        assertEquals("442-9918-001", read("Order #442-9918-001 is out for delivery").order)
        assertNull(read("Dispatched: your package is on its way").item)
    }

    @Test
    fun findsTheDayItShouldArrive() {
        assertEquals(LocalDate.of(2026, 12, 22), read("Shipped! Expected delivery by 22 Dec.").expected)
        assertEquals(LocalDate.of(2026, 12, 21), read("Your parcel is in transit and will be delivered by Mon, 21-12-2026").expected)
        assertEquals(LocalDate.of(2027, 1, 3), read("Shipped. Arriving by 3 Jan").expected)
        assertEquals(LocalDate.of(2026, 12, 18), read("Out for delivery today").expected)
        assertNull(read("Dispatched: your package is on its way").expected)
    }

    private val hour = 3_600_000L

    private fun text(id: String, body: String, hoursAgo: Long, from: String = "JM-SHOPIX-S") =
        Interaction(id, "", body, "", number = from, timestamp = sent - hoursAgo * hour, incoming = true)

    @Test
    fun showsEachParcelOnceAtItsLatestStage() {
        val list =
            parcels(
                listOf(
                    text("1", "Out for delivery: Blue Running Shoes will reach you today. Order ID OD4471829", 1),
                    text("2", "Your order for Blue Running Shoes has been shipped. Order ID OD4471829", 30),
                    text("3", "Your order for Desk Lamp has been shipped. Order ID OD5550001", 5),
                    text("4", "We tried to deliver your parcel today. Order #KX-990011", 2, from = "VM-FASTEX-S"),
                    text("5", "Free delivery on orders above Rs 499! Shop now", 1, from = "AD-SHOPIX-P"),
                ),
                now = sent,
                zone = india,
            )
        assertEquals(listOf("4", "1", "3"), list.map { it.message.id })
        assertEquals(listOf(Stage.Missed, Stage.OutForDelivery, Stage.Shipped), list.map { it.delivery.stage })
    }

    @Test
    fun dropsParcelsThatAreDoneOrStale() {
        val list =
            parcels(
                listOf(
                    text("1", "Delivered: your Desk Lamp order OD5550001 was handed over to you.", 3),
                    text("2", "Your order for Desk Lamp has been shipped. Order ID OD5550001", 40),
                    text("3", "Delivered: your order OD7770002 has been delivered.", 30),
                    text("4", "Your order for Old Kettle has been shipped. Order ID OD1110003", 24 * 20),
                    text("5", "Your parcel is on its way", 2, from = "+919876500012"),
                ),
                now = sent,
                zone = india,
            )
        // Delivered in the last day stays so the person sees it arrived. A friend is not a shop.
        assertEquals(listOf("1"), list.map { it.message.id })
    }

    @Test
    fun theThingInAParcelIsNamedWithOrWithoutItsOrder() {
        assertEquals("Desk lamp", read("Your order SX-20418 of Desk lamp is out for delivery today.").item)
        assertEquals("Desk lamp", read("Your order for Desk lamp has been shipped.").item)
        assertNull(read("Your order SX-20418 is out for delivery today.").item)
    }

    @Test
    fun aHandoverCodeMustNameTheParcel() {
        fun text(id: String, body: String, from: String = "JM-SHOPIX-S") = app.chirl.Interaction(id, "", body, "", from, 5, incoming = true, code = findCode(body))
        val lamp = Parcel(text("p", "Your order SX-20418 of Desk lamp is out for delivery today."), Delivery(Stage.OutForDelivery, item = "Desk lamp"))
        val code = text("a", "6630 is the delivery code for your Desk lamp. Tell it to the driver.")
        assertEquals("6630", lamp.handover(listOf(code))?.value)
        assertEquals(null, lamp.handover(listOf(text("b", "6630 is the delivery code for your Chair."))))
        assertEquals(null, lamp.handover(listOf(code.copy(number = "JM-OTHER-S"))))
    }
}
