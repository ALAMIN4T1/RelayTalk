package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertTrue("Expected non-blank app_name", appName.isNotBlank())
  }

  @Test
  fun `relay envelope v3 json round trip preserves private recipient`() {
    val privateEnv = com.example.core.RelayEnvelope(
      msgId = "msg-123",
      type = com.example.core.PacketType.PHOTO,
      senderId = "node-a",
      senderName = "Ali",
      recipientId = "node-b",
      timestampMs = 1_700_000_000_000L,
      ttl = 6,
      maxTtl = 7,
      routeTrail = listOf("Ali", "Bridge"),
      encryptedPayloadB64 = "cGF5bG9hZA==",
      hasInternet = false,
      nearbyCount = 2
    )

    val decoded = com.example.core.RelayEnvelope.fromJsonBytes(privateEnv.toJsonBytes())
    assertNotNull(decoded)
    assertEquals("msg-123", decoded?.msgId)
    assertEquals(com.example.core.PacketType.PHOTO, decoded?.type)
    assertEquals("node-b", decoded?.recipientId)
    assertTrue(decoded?.isPrivate == true)
    assertEquals(listOf("Ali", "Bridge"), decoded?.routeTrail)
  }

  @Test
  fun `relay envelope v4 live voice chunk round trip preserves stream metadata`() {
    val chunkEnv = com.example.core.RelayEnvelope(
      msgId = "stream1_3",
      type = com.example.core.PacketType.VOICE_LIVE,
      senderId = "node-a",
      senderName = "Ali",
      recipientId = "node-b",
      timestampMs = 1_700_000_000_123L,
      ttl = 7,
      maxTtl = 7,
      sampleRate = 8000,
      durationMs = 1280L,
      routeTrail = listOf("Ali"),
      encryptedPayloadB64 = "Y2h1bms=",
      hasInternet = false,
      nearbyCount = 1,
      streamId = "stream1",
      seq = 3,
      isFinal = true
    )

    val decoded = com.example.core.RelayEnvelope.fromJsonBytes(chunkEnv.toJsonBytes())
    assertNotNull(decoded)
    assertEquals(com.example.core.PacketType.VOICE_LIVE, decoded?.type)
    assertEquals("stream1", decoded?.streamId)
    assertEquals(3, decoded?.seq)
    assertTrue(decoded?.isFinal == true)
    assertEquals("node-b", decoded?.recipientId)
  }
}
