package com.bitnib.studio.ai

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class ReferenceImagePayloadTest {

    @Test
    fun referenceOnlyMessageEncodesTextCaptionAndImagePart() {
        val msg = OpenAiMessage.user("draw this", null, "REFBASE64")
        val encoded = OpenAiCompatClient.encodeMessage(msg)
        val content = encoded.get("content") as JSONArray
        assertEquals(3, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("draw this", content.getJSONObject(0).getString("text"))
        assertEquals("text", content.getJSONObject(1).getString("type"))
        assertEquals(
            "Reference image to convert into pixel art:",
            content.getJSONObject(1).getString("text")
        )
        assertEquals("image_url", content.getJSONObject(2).getString("type"))
        assertEquals(
            OpenAiCompatClient.DATA_URL_PREFIX + "REFBASE64",
            content.getJSONObject(2).getJSONObject("image_url").getString("url")
        )
    }

    @Test
    fun canvasAndReferenceImagesAreBothAttachedInOrder() {
        val msg = OpenAiMessage.user("compare and redraw", "CANVASBASE64", "REFBASE64")
        val content = OpenAiCompatClient.encodeMessage(msg).get("content") as JSONArray
        assertEquals(4, content.length())
        assertEquals("text", content.getJSONObject(0).getString("type"))
        assertEquals("compare and redraw", content.getJSONObject(0).getString("text"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
        assertEquals(
            OpenAiCompatClient.DATA_URL_PREFIX + "CANVASBASE64",
            content.getJSONObject(1).getJSONObject("image_url").getString("url")
        )
        assertEquals("text", content.getJSONObject(2).getString("type"))
        assertEquals("image_url", content.getJSONObject(3).getString("type"))
        assertEquals(
            OpenAiCompatClient.DATA_URL_PREFIX + "REFBASE64",
            content.getJSONObject(3).getJSONObject("image_url").getString("url")
        )
    }

    @Test
    fun plainTextUserMessageStaysAString() {
        val encoded = OpenAiCompatClient.encodeMessage(OpenAiMessage.user("hello"))
        assertEquals("hello", encoded.get("content"))
        assertFalse(encoded.get("content") is JSONArray)
        val payload: JSONObject = OpenAiCompatClient.buildChatPayload(
            ChatRequest(
                baseUrl = "https://api.openai.com/v1",
                apiKey = "k",
                model = "m",
                messages = listOf(OpenAiMessage.user("hello"))
            )
        )
        val wire = payload.getJSONArray("messages").getJSONObject(0)
        assertEquals("user", wire.getString("role"))
        assertEquals("hello", wire.getString("content"))
    }
}
