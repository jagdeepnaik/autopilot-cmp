package com.amc.common.hash

import kotlin.test.Test
import kotlin.test.assertEquals

/** [Sha256] gives the published SHA-256 test values. */
class Sha256Test {
    @Test
    fun `given empty input then it gives the standard digest`() =
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.hex(ByteArray(0)))

    @Test
    fun `given abc then it gives the standard digest`() = assertEquals(
        "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
        Sha256.hex("abc".encodeToByteArray()),
    )

    @Test
    fun `given input longer than one block then it gives the standard digest`() = assertEquals(
        "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
        Sha256.hex("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()),
    )
}
