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

  @Test
  fun `update checker parses custom manifest and github releases json`() {
    val customJson = """
      {
        "versionCode": 210,
        "versionName": "2.1",
        "downloadUrl": "https://example.com/relaytalk-2.1.apk",
        "changelog": "Faster alarm pickup",
        "announcementId": "ann-2026-1",
        "announcementText": "Welcome to RelayTalk 2.0!"
      }
    """.trimIndent()
    val parsedCustom = com.example.core.UpdateChecker.parseManifestJson(customJson, 200)
    assertNotNull(parsedCustom)
    assertEquals(210, parsedCustom?.versionCode)
    assertEquals("2.1", parsedCustom?.versionName)
    assertEquals("https://example.com/relaytalk-2.1.apk", parsedCustom?.downloadUrl)
    assertEquals("ann-2026-1", parsedCustom?.announcementId)

    val ghJson = """
      {
        "tag_name": "v2.2.0",
        "html_url": "https://github.com/org/repo/releases/tag/v2.2.0",
        "body": "Bug fixes and Bangla polish",
        "assets": [
          { "name": "notes.txt", "browser_download_url": "https://example.com/notes.txt" },
          { "name": "RelayTalk-2.2.apk", "browser_download_url": "https://example.com/RelayTalk-2.2.apk" }
        ]
      }
    """.trimIndent()
    val parsedGh = com.example.core.UpdateChecker.parseManifestJson(ghJson, 200)
    assertNotNull(parsedGh)
    assertEquals("2.2.0", parsedGh?.versionName)
    assertEquals("https://example.com/RelayTalk-2.2.apk", parsedGh?.downloadUrl)
    assertTrue((parsedGh?.versionCode ?: 0) > 200)
  }

  @Test
  fun `locale manager wraps bangla and english string resources`() {
    val base = ApplicationProvider.getApplicationContext<Context>()
    val enCtx = com.example.core.LocaleManager.wrapContext(base, "en")
    val bnCtx = com.example.core.LocaleManager.wrapContext(base, "bn")
    assertEquals("Radio", enCtx.getString(R.string.nav_radio))
    assertEquals("রেডিও", bnCtx.getString(R.string.nav_radio))
    assertEquals("GPS বন্ধ", bnCtx.getString(R.string.gps_off_badge))
    assertTrue(bnCtx is android.content.ContextWrapper)
    assertTrue((bnCtx as android.content.ContextWrapper).baseContext === base)
  }
}
