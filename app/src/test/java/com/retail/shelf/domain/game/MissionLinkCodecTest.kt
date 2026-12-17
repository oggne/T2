package com.retail.shelf.domain.game

import com.retail.shelf.domain.manager.TargetManager.Department
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class MissionLinkCodecTest {

    @Test
    fun `encode and decodeToken roundtrip preserves Russian items budget sender and escaping`() {
        val payload = MissionLinkCodec.SharedMissionPayload(
            title = "Операция | Борщ",
            sender = "Жена",
            note = "Возьми свежую сметану!\nБез замены",
            budget = 2500f,
            items = listOf(
                MissionLinkCodec.SharedMissionItem("Молоко 3.2%", 2f, 110f, Department.DAIRY),
                MissionLinkCodec.SharedMissionItem("Свёкла", 1.5f, 65f, Department.VEGETABLES),
                MissionLinkCodec.SharedMissionItem("Говядина", 1f, 590f, Department.MEAT),
            ),
        )

        val token = MissionLinkCodec.encode(payload)
        assertTrue(token.startsWith("z"))

        val decoded = MissionLinkCodec.decodeToken(token)
        assertNotNull(decoded)
        assertEquals("Операция | Борщ", decoded!!.title)
        assertEquals("Жена", decoded.sender)
        assertEquals("Возьми свежую сметану!\nБез замены", decoded.note)
        assertEquals(2500f, decoded.budget, 0.01f)
        assertEquals(3, decoded.items.size)
        assertEquals("Молоко 3.2%", decoded.items[0].name)
        assertEquals(2f, decoded.items[0].quantity, 0.01f)
        assertEquals(Department.DAIRY, decoded.items[0].department)
        assertEquals(1.5f, decoded.items[1].quantity, 0.01f)
        assertEquals(Department.MEAT, decoded.items[2].department)
    }

    @Test
    fun `decodeToken supports uncompressed u prefix fallback for browser environments`() {
        val raw = "v1|Тест миссия|Жена|1200|Быстро\nХлеб|1|60|BAKERY\nКефир|2|95|DAIRY"
        val uToken = "u" + Base64.getUrlEncoder().withoutPadding().encodeToString(raw.toByteArray(Charsets.UTF_8))

        val decoded = MissionLinkCodec.decodeToken(uToken)
        assertNotNull(decoded)
        assertEquals("Тест миссия", decoded!!.title)
        assertEquals(2, decoded.items.size)
        assertEquals("Хлеб", decoded.items[0].name)
        assertEquals(Department.BAKERY, decoded.items[0].department)
        assertEquals(Department.DAIRY, decoded.items[1].department)
    }

    @Test
    fun `extractFromAnyTextOrUri handles custom scheme https link play referrer and clipboard marker`() {
        val payload = MissionLinkCodec.SharedMissionPayload(
            title = "Завтрак",
            sender = "Жена",
            budget = 900f,
            items = listOf(MissionLinkCodec.SharedMissionItem("Яйца С1", 1f, 130f, Department.DAIRY)),
        )
        val token = MissionLinkCodec.encode(payload)

        val fromCustomUri = MissionLinkCodec.extractFromAnyTextOrUri("t2mission://mission?m=$token")
        assertEquals("Завтрак", fromCustomUri?.title)

        val fromHttps = MissionLinkCodec.extractFromAnyTextOrUri("https://demo.github.io/t2-mission?m=$token")
        assertEquals(1, fromHttps?.items?.size)

        val fromPlayReferrer = MissionLinkCodec.extractFromAnyTextOrUri("utm_source=wife&t2m%3D$token")
        assertEquals("Яйца С1", fromPlayReferrer?.items?.firstOrNull()?.name)

        val shareMessage = MissionLinkCodec.buildShareMessage(payload)
        val fromClipboard = MissionLinkCodec.extractFromAnyTextOrUri(shareMessage)
        assertEquals("Жена", fromClipboard?.sender)
        assertEquals("Яйца С1", fromClipboard?.items?.firstOrNull()?.name)
    }

    @Test
    fun `decodeToken and extractToken safely reject invalid inputs`() {
        assertNull(MissionLinkCodec.decodeToken(""))
        assertNull(MissionLinkCodec.decodeToken("xInvalidPrefix123"))
        assertNull(MissionLinkCodec.decodeToken("zNotValidBase64OrDeflate!!!"))
        assertNull(MissionLinkCodec.extractToken("обычный текст без ссылки на миссию"))
    }
}
