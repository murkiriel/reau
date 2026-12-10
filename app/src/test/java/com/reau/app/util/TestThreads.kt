package com.reau.app.util

/**
 * The name a test gave a thread, as it is when no coroutine is running on it. With assertions on (the unit tests' JVM) kotlinx.coroutines debug mode
 * appends " @coroutine#N" to the name of the thread for as long as a coroutine runs there, and takes it back only after the coroutine has handed its result on:
 * a test thread that wakes up with that result may read the name in that moment (HomeLoadTest failed so on the CI, 09/12/2026: 4 in 200000 runs of a loop that only
 * asked the name). A test that checks the thread a coroutine ran on by its name uses this. Only the plain mark is taken off: a coroutine given a CoroutineName("x")
 * makes it " @x#N", which this does not remove.
 */
internal fun Thread.plainName(): String = name.substringBefore(" @coroutine#")
