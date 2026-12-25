package app.chirl.smart

import app.chirl.Interaction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Samples are written by hand. Every PNR, train, flight and seat here is made up. */
class TripsTest {
    private fun trip(text: String, sender: String = "JM-RAILIN-S") = readTrip(text, sender)

    @Test
    fun knowsATrainAFlightAndABus() {
        val train = trip("PNR:4512345678,TRN:12951,DOJ:24-12-26,3A,BCT-NDLS,DP:16:35,Boarding at BCT only,B2 32")!!
        assertEquals(TripKind.Train, train.kind)
        assertEquals("4512345678", train.pnr)
        val flight = trip("Your booking is confirmed. PNR: X7YZ9Q. Flight 6E 2134 DEL-BOM on 26 Dec 2026, dep 07:45.", "AX-SKYAIR-S")!!
        assertEquals(TripKind.Flight, flight.kind)
        assertEquals("X7YZ9Q", flight.pnr)
        val bus = trip("Bus ticket confirmed. PNR TT123456. Pune to Goa, 27 Dec, 21:30. Seat 12", "VM-BUSGO-S")!!
        assertEquals(TripKind.Bus, bus.kind)
        assertEquals("TT123456", bus.pnr)
    }

    @Test
    fun ignoresTextsThatAreNotABooking() {
        assertNull(trip("Book train tickets on RailIn and get 10% off. T&C apply", "AD-RAILIN-P"))
        assertNull(trip("Your flight miles balance is 2,400", "AX-SKYAIR-S"))
        assertNull(trip("Reached the station, where are you?", "+919876500012"))
    }

    @Test
    fun readsPlacesWrittenInCapitals() {
        val train = trip("PNR 4512345678. Train 12127 PUNE-MUMBAI, 26 Dec, 07:15. Coach C2, berth 41")!!
        assertEquals("Pune", train.from)
        assertEquals("Mumbai", train.to)
        assertNull(trip("PNR 4512345678. Train 12127. COACH-SLEEPER")!!.from)
    }

    // 20 Dec 2026, 10:00 in India.
    private val india = ZoneId.of("Asia/Kolkata")
    private val sent = LocalDate.of(2026, 12, 20).atTime(10, 0).atZone(india).toInstant().toEpochMilli()

    private fun read(text: String, sender: String = "JM-RAILIN-S") = readTrip(text, sender, sent, india)!!

    @Test
    fun readsTheJourney() {
        val train = read("PNR:4512345678,TRN:12951,DOJ:24-12-26,3A,BCT-NDLS,DP:16:35,Boarding at BCT only,B2 32")
        assertEquals("12951", train.number)
        assertEquals("BCT", train.from)
        assertEquals("NDLS", train.to)
        assertEquals(LocalDate.of(2026, 12, 24), train.day)
        assertEquals(LocalTime.of(16, 35), train.time)
        assertEquals("B2 32", train.seat)

        val flight = read("Your booking is confirmed. PNR: X7YZ9Q. Flight 6E 2134 DEL-BOM on 26 Dec 2026, dep 07:45.", "AX-SKYAIR-S")
        assertEquals("6E 2134", flight.number)
        assertEquals("DEL", flight.from)
        assertEquals("BOM", flight.to)
        assertEquals(LocalDate.of(2026, 12, 26), flight.day)
        assertEquals(LocalTime.of(7, 45), flight.time)

        val bus = read("Bus ticket confirmed. PNR TT123456. Pune to Goa, 3 Jan, 21:30. Seat 12", "VM-BUSGO-S")
        assertEquals("Pune", bus.from)
        assertEquals("Goa", bus.to)
        assertEquals(LocalDate.of(2027, 1, 3), bus.day)
        assertEquals(LocalTime.of(21, 30), bus.time)
        assertEquals("12", bus.seat)
    }

    @Test
    fun knowsWhenItIsCancelled() {
        assertEquals(true, read("PNR 4512345678 for TRN 12951 DOJ 24-12-26 is cancelled. Refund of Rs 1,240 initiated.").cancelled)
        assertEquals(false, read("PNR:4512345678,TRN:12951,DOJ:24-12-26,3A,BCT-NDLS,DP:16:35").cancelled)
    }

    private val hour = 3_600_000L

    private fun text(id: String, body: String, hoursAgo: Long, from: String = "JM-RAILIN-S") =
        Interaction(id, "", body, "", number = from, timestamp = sent - hoursAgo * hour, incoming = true)

    @Test
    fun listsEachJourneyOnceSoonestFirst() {
        val list =
            trips(
                listOf(
                    text("1", "PNR 4512345678 chart prepared. TRN 12951 DOJ 24-12-26 Coach B2 Berth 32", 1),
                    text("2", "PNR:4512345678,TRN:12951,DOJ:24-12-26,3A,BCT-NDLS,DP:16:35,B2 32", 200),
                    text("3", "Booking confirmed. PNR: X7YZ9Q. Flight 6E 2134 DEL-BOM on 22 Dec 2026, dep 07:45.", 50, "AX-SKYAIR-S"),
                    text("4", "PNR:4598765432,TRN:12001,DOJ:15-12-26,CC,NDLS-BPL,DP:06:00", 300),
                ),
                now = sent,
                zone = india,
            )
        // The train on the 15th has gone. The flight is sooner than the train.
        assertEquals(listOf("3", "1"), list.map { it.message.id })
        assertEquals("BCT", list[1].trip.from)
    }

    @Test
    fun keepsWhatAnEarlierTextSaidWhenALaterOneLeavesItOut() {
        val list =
            trips(
                listOf(
                    text("1", "PNR 4512345678 chart prepared. TRN 12951 DOJ 24-12-26 Coach B2 Berth 32", 1),
                    text("2", "PNR:4512345678,TRN:12951,DOJ:24-12-26,3A,BCT-NDLS,DP:16:35,B2 30", 200),
                ),
                now = sent,
                zone = india,
            )
        val trip = list.single().trip
        assertEquals("B2 32", trip.seat)
        assertEquals("NDLS", trip.to)
        assertEquals(java.time.LocalTime.of(16, 35), trip.time)
    }
}
