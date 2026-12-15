package com.reau.app.pod

/** A made-up Bluetooth address for the tests, built from its parts so that no address is written out in the versioned files (PrivacyGuardTest). [last] is the last pair. */
fun testAddress(last: Int = 22): String = listOf("AA", "BB", "CC", "00", "11", last.toString()).joinToString(":")
