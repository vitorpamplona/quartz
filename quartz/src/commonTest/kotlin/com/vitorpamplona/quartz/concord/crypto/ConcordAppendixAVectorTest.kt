/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package com.vitorpamplona.quartz.concord.crypto

import com.vitorpamplona.quartz.concord.cord03Channels.ConcordChannelKeys
import com.vitorpamplona.quartz.nip01Core.core.hexToByteArray
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Every test vector CORD-02 Appendix A.6 publishes (spec 7e4eb23), each against the derivation
 * Quartz addresses the wire with. A vector that moves means every prior event is re-addressed.
 */
class ConcordAppendixAVectorTest {
    private fun bytes(b: Int) = ByteArray(32) { b.toByte() }

    private val cid = bytes(0x01)
    private val channel = bytes(0x02)
    private val member = bytes(0x03)

    @Test
    fun coordinates() {
        assertEquals("087cc31d524f398b0810e36aa18b9d135427514c3788382c39c50c0bc50381f3", ConcordKeyDerivation.grantCoordinate(cid, member).toHexKey())
        assertEquals("cf2767777adcceb8a2ce51d5c3d3c20de9c74bf4867bc2373e5b12eacb5c73d8", ConcordKeyDerivation.banlistCoordinate(cid).toHexKey())
        assertEquals("3fbe677b7b2bbddc50d08a428d4e61c8e4c7fdba586d13f1b0f421ab906eeebd", ConcordKeyDerivation.everyoneCoordinate(cid).toHexKey())
        assertEquals("d09129fb5961dc61a181cdfaa2c6588396465ebbdb2c45d79b3fae0b9ad71955", ConcordKeyDerivation.editionBinding(cid).toHexKey())
        assertEquals("e252eea5e2d7172d166c2dc9c6902df736180fb2105bfaf859f990f509be57d1", ConcordKeyDerivation.tenureCoordinate(cid, member, bytes(0x04)).toHexKey())
        assertEquals("6b08541be1e17ef80f2552273d2534d5b6eac9ab244c4044d2cf150cecfab49f", ConcordKeyDerivation.syncCoordinate(cid, channel).toHexKey())
        assertEquals("f79c6f82f7076ca71112846c985a42acee711f95e2b37aaf05ed4777b0779324", ConcordKeyDerivation.writersCoordinate(cid, channel).toHexKey())
        assertEquals("6e1aa2cb6c78baed7d417d2f6432b1b651b8b605db58515d0749f400b0593a00", ConcordKeyDerivation.pinsCoordinate(cid, channel).toHexKey())
        val everyone = ConcordKeyDerivation.everyoneCoordinate(cid)
        assertEquals("5b337620f7f8d929a0434be597e20ce5c4440bce8c377eb41e0b3b250b6a0ffe", ConcordKeyDerivation.aclCoordinate(cid, channel, "everyone", everyone).toHexKey())
        assertEquals("cf60d1469c48371fe46a8a2643b4dc0e9da025ba3ac1b08c07acc63ca27d1393", ConcordKeyDerivation.aclCoordinate(cid, channel, "role", bytes(0x05)).toHexKey())
        assertEquals("1ac57124b4398297a2ac7c96099cef0f21b206e3602921f740c89408c3e69ed1", ConcordKeyDerivation.aclCoordinate(cid, channel, "member", member).toHexKey())
    }

    private val secret = ByteArray(32) { it.toByte() }
    private val id = ByteArray(32) { (0xff - it).toByte() }
    private val alt = bytes(0x11)

    @Test
    fun planeKeysAndAddresses() {
        assertEquals("1a99a5958bf9fcc5336e6e19db42aabf36ffbfa12f38a1d5fbde2ae383ed751b", ConcordKeyDerivation.hkdf32(secret, ConcordKeyDerivation.buildInfo(ConcordLabels.CHANNEL, id, 0)).toHexKey())
        val channelKey = ConcordChannelKeys.publicChannel(secret, id, 0)
        assertEquals("7a5c5dff759a63f1fc2779864487432bae3d1ea72c4ffabd39f4c1fdaf62097a", channelKey.publicKeyHex)
        assertEquals("f20c7d192cc87615d7341e86f38f85303f4708b40232d4fea521ab8217767391", ConcordChannelKeys.privateChannel(secret, id, 0x0102030405060708L).publicKeyHex)
        assertEquals("c43df20bf4d6eeaea5149619662ffe9b211f31e11bb4a59f56b6e906f702d46f", ConcordKeyDerivation.controlPlaneKey(secret, id, 0).publicKeyHex)
        assertEquals("718aef388257f3fd9f1bfae5cf2cbd0594a2ffc31adb5c1fe22c502c046acaee", ConcordKeyDerivation.controlSignerKey(secret, id, 0).publicKeyHex)
        assertEquals("ad09de582026fa7a052db18bb5827fa24c15e929d59aadcc91efb8508f5368ad", ConcordKeyDerivation.guestbookPlaneKey(secret, id, 0).publicKeyHex)
        assertEquals("901126284c4d1dfd5e753aa866e28b498825c3382611d1f5d5e929de0bcae15e", ConcordKeyDerivation.channelAccessKey(secret, id, 0).publicKeyHex)
        assertEquals("7a5b45238020c162ffb7237c680934cf088ddfa47e1d5e2d630450672bc32555", ConcordKeyDerivation.channelWriterKey(secret, id, 1).publicKeyHex)
        assertEquals("7c55cdb957e9db2b4800d687b2a07d3f7066b1a35824a1e86ba871f55e87e8b5", ConcordKeyDerivation.channelRekeyAddress(secret, id, 1).publicKeyHex)
        assertEquals("fb2fa44fba66ba15595f784255a1cb569531db8784432ac0e4fe838498dd9dea", ConcordKeyDerivation.baseRekeyAddress(secret, id, 1).publicKeyHex)
        assertEquals("4d3d55d88fdf9d9c2089651e5cbb0dfa93b6b9b10cdcb2319b0dce1a1398096a", ConcordKeyDerivation.dissolvedPlaneKey(id).publicKeyHex)
        assertEquals("342deb400e191f0f52c81f27600934552550beb85aa9bf169f02d0e7f826cf74", ConcordKeyDerivation.recipientLocator(secret, alt, id, 3).toHexKey())
        assertEquals("94bf8b0d89e579ddaeccf8d9db3f5de5c86a1259c597f2560ff0120173bc5e1f", ConcordKeyDerivation.inviteBundleKey(ByteArray(16) { 0x07 }).toHexKey())
        assertEquals("5beb1665f03b5bdbd02dcb3e644a9c7ebca0e0c86b26767c7588470e4603f5dc", ConcordKeyDerivation.wrapOwnerKey(secret, channelKey.publicKeyHex.hexToByteArray(), alt).publicKeyHex)
    }

    @Test
    fun voiceKeys() {
        val media = ConcordKeyDerivation.voiceMediaKey(secret, id, 0)
        assertEquals("8ab5b935c5e17f156563860ae6263f3700bfd836c326f8b3d7082be2fbaef6a0", media.toHexKey())
        assertEquals("7591f1306c265ee1dce6a07b72c76fadb3af13bf9ccce0d284cb3af6134211a1", ConcordKeyDerivation.voiceSignerKey(secret, id, 0).publicKeyHex)
        assertEquals("9ce1c11a39ce16a84b72c2697724a39e5c41ec07f4d703dcb01241271837599e", ConcordKeyDerivation.voiceSenderKey(media, "00112233445566778899aabbccddeeff").toHexKey())
    }

    @Test
    fun communityIdAndEpochCommitment() {
        assertEquals("2b790bd59df98bdc52092b74ebd6933a89ef8eaeecc9030861cbdeae7c814c46", ConcordKeyDerivation.communityId(secret, alt).toHexKey())
        assertEquals("3e6d6a3c9973c16d1ca7c5602d36979927c55c21a7e2c840f883af3f047e80a4", ConcordKeyDerivation.epochKeyCommitment(2, secret).toHexKey())
    }
}
