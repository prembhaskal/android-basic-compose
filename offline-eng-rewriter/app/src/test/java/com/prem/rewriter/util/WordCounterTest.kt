package com.prem.rewriter.util

import org.junit.Assert.assertEquals
import org.junit.Test

class WordCounterTest {

    @Test
    fun `empty and whitespace-only strings return zero`() {
        assertEquals(0, WordCounter.countWords(""))
        assertEquals(0, WordCounter.countWords("    "))
        assertEquals(0, WordCounter.countWords("\n\t  \r\n"))
    }

    @Test
    fun `punctuation-only strings return zero`() {
        assertEquals(0, WordCounter.countWords("..."))
        assertEquals(0, WordCounter.countWords("--- !? (),;:\"'"))
    }

    @Test
    fun `counts standard sentences ignoring surrounding punctuation`() {
        val text = "Hello, world! This is a test: does it work? (Yes.)"
        assertEquals(10, WordCounter.countWords(text))
    }

    @Test
    fun `treats contractions and hyphenated compounds as single words`() {
        val text = "I don't think it's a well-known, non-native phrase."
        assertEquals(8, WordCounter.countWords(text))
    }

    @Test
    fun `handles curly apostrophes and dashes between words`() {
        val text = "It’s simple—really simple—for 4–5 sentences."
        assertEquals(8, WordCounter.countWords(text))
    }

    @Test
    fun `handles multiline drafts with extra spaces`() {
        val text = "First line here.\n\n   Second   line\twith tabs."
        assertEquals(7, WordCounter.countWords(text))
    }

    @Test
    fun `counts exact boundary sizes for warning and limit`() {
        val words150 = List(150) { "word$it" }.joinToString(" ")
        val words200 = List(200) { "word$it" }.joinToString(" ")
        val words201 = List(201) { "word$it" }.joinToString(" ")

        assertEquals(150, WordCounter.countWords(words150))
        assertEquals(200, WordCounter.countWords(words200))
        assertEquals(201, WordCounter.countWords(words201))
    }
}
