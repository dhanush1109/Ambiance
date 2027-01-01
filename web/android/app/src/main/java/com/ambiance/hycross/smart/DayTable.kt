package com.ambiance.hycross.smart

import com.ambiance.hycross.cabin.Light

/**
 * The days of the country that can have a light of their own.
 *
 * Those that follow the moon are written out for the years to come: each date was taken from two published calendars, and
 * then worked out once more from the sun and the moon (1 January 2027). After the last of them there is no such light, until
 * the table is carried on: a day too early would be worse than none. Eid and Bakrid wait for the young moon to be seen, and
 * may be a day later than any table says. Janmashtami is kept across a midnight, by some on the one day and by some on the other.
 *
 * The colours are steady, and never red beside blue.
 */
object DayTable {
    private fun light(hex: String, level: Int) = Light(hex, level)

    private val TIRANGA = light("#ff8a1f", 7) to light("#12b84a", 6)
    private val EID = light("#1fd070", 6) to light("#e8e0b0", 5)

    val ALL: List<SpecialDay> = listOf(
        SpecialDay("newyear", "New Year", light("#ffc24a", 7), light("#8a2bff", 4), true, "01-01"),
        SpecialDay(
            "pongal", "Pongal and Sankranti", light("#ffb300", 7), light("#2fb35a", 4), false, null,
            listOf("2027-01-15", "2028-01-15", "2029-01-14", "2030-01-14", "2031-01-15"),
        ),
        SpecialDay("republic", "Republic Day", TIRANGA.first, TIRANGA.second, true, "01-26"),
        SpecialDay(
            "holi", "Holi", light("#ff2fa0", 8), light("#1fd0a0", 7), true, null,
            listOf("2027-03-22", "2028-03-11", "2029-03-01", "2030-03-20", "2031-03-09"),
        ),
        SpecialDay(
            "eid", "Eid", EID.first, EID.second, false, null,
            listOf("2027-03-10", "2028-02-27", "2029-02-15", "2030-02-05", "2031-01-25"), sighted = true,
        ),
        SpecialDay(
            "bakrid", "Bakrid", EID.first, EID.second, false, null,
            listOf("2027-05-17", "2028-05-05", "2029-04-25", "2030-04-14", "2031-04-03"), sighted = true,
        ),
        SpecialDay(
            "rakhi", "Raksha Bandhan", light("#ff6fa5", 6), light("#ffb300", 4), false, null,
            listOf("2027-08-17", "2028-08-05", "2029-08-23", "2030-08-13", "2031-08-02"),
        ),
        SpecialDay("independence", "Independence Day", TIRANGA.first, TIRANGA.second, true, "08-15"),
        SpecialDay(
            "janmashtami", "Janmashtami", light("#1fb0c8", 6), light("#ffc04a", 4), false, null,
            listOf("2027-08-24", "2027-08-25", "2028-08-13", "2028-08-14", "2029-08-31", "2029-09-01", "2030-08-20", "2030-08-21", "2031-08-09", "2031-08-10"),
        ),
        SpecialDay(
            "ganesh", "Ganesh Chaturthi", light("#ff7a12", 7), light("#ffc814", 4), false, null,
            listOf("2027-09-04", "2028-08-23", "2029-09-11", "2030-09-01", "2031-09-20"),
        ),
        SpecialDay(
            "onam", "Onam", light("#ffc814", 7), light("#12b84a", 4), false, null,
            listOf("2027-09-12", "2028-09-01", "2029-08-22", "2030-09-09", "2031-08-30"),
        ),
        SpecialDay(
            "dussehra", "Dussehra", light("#ffb300", 7), light("#ff5a0a", 5), false, null,
            listOf("2027-10-09", "2028-09-27", "2029-10-16", "2030-10-06", "2031-10-25"),
        ),
        SpecialDay(
            "diwali", "Diwali", light("#ffb01f", 8), light("#c2185b", 6), true, null,
            listOf("2027-10-29", "2028-10-17", "2029-11-05", "2030-10-26", "2031-11-14"),
        ),
        SpecialDay(
            "gurunanak", "Guru Nanak Jayanti", light("#ff8a1f", 7), light("#e8e0b0", 5), false, null,
            listOf("2027-11-14", "2028-11-02", "2029-11-21", "2030-11-10", "2031-11-28"),
        ),
        SpecialDay("christmas", "Christmas", light("#ff1a2e", 7), light("#12b84a", 6), false, "12-25"),
    )

    /** The light of a birthday, until the owner gives it another. */
    val BIRTHDAY = light("#ff4fa5", 7) to light("#ffb300", 5)
}
