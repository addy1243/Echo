package dev.echo.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class CanvasFormatTest {
    @Test fun portablePromptIncludesOnlyTheBriefAndTheCompleteSpecification() {
        val spec = File("src/main/assets/CanvasPrompt.txt").readText()
        val prompt = canvasPrompt(spec, "  Violet ocean at midnight  ")
        assertTrue(prompt.contains("Design idea: Violet ocean at midnight"))
        assertTrue(prompt.endsWith(spec))
        assertEquals(spec, canvasPrompt(spec, "  "))
        assertTrue(canvasDocument(prompt.substringAfter("Example:\n")).contains("data-echo=\"time\""))
    }

    @Test fun acceptsSingleAiCodeFenceButNeverStripsSurroundingProse() {
        val design = File("src/main/assets/Aurora.html").readText().trim()
        val fenced = "```html\n$design\n```"
        assertEquals(design, pastedCanvas(fenced))
        assertEquals(design, pastedCanvas(design))
        assertThrows(IllegalArgumentException::class.java) { canvasDocument(pastedCanvas("Hello\n$fenced")) }
    }
    private val start = "<!-- Echo Canvas v1 -->\n<style>.a{color:#fff}</style>"
    @Test fun accentAloneRequestsArtworkRegardlessOfVarCaseOrWhitespace() {
        for (color in listOf("var(--accent)", "var( --accent)", "VAR(--accent)", "VaR(\n--accent , red)")) {
            val document = canvasDocument(start.replace("#fff", color) + "<div class=\"a\">Clock</div>")
            assertTrue(color, canvasNeedsArtwork(document))
        }
    }

    @Test fun onlyTheExactCaseSensitiveAccentPropertyRequestsArtwork() {
        for (color in listOf("#fff", "var(--Accent)", "var(--accent-alt)")) {
            val document = canvasDocument(start.replace("#fff", color) + "<div class=\"a\">Clock</div>")
            assertFalse(color, canvasNeedsArtwork(document))
        }
    }

    @Test fun bundledExampleAndPromptExampleAreValid() {
        val assets = File("src/main/assets")
        val example = File(assets, "Aurora.html").readText()
        assertTrue(canvasDocument(example).contains("Content-Security-Policy"))
        assertTrue(canvasDocument(File(assets, "CanvasPrompt.txt").readText().substringAfter("Example:\n"))
            .contains("data-echo=\"time\""))
    }
    @Test fun dataIsNotMarkup() {
        val doc = canvasDocument(start + "<div class=\"a\">A & B {{title}} {{artwork}}</div>")
        assertTrue(doc.contains("A &amp; B"))
        assertTrue(doc.contains("<img data-echo"))
        assertFalse(doc.contains("{{title}}"))
    }
    @Test fun rejectsInvalidOrActiveContent() {
        for (body in listOf("<script>alert(1)</script>", "<div onclick='x'>x</div>", "<div>{{password}}</div>",
            "<iframe></iframe>", "<div>", "<span></div>", "<img src='file:///etc/hosts'>", "<div>".repeat(500))) {
            assertThrows(IllegalArgumentException::class.java) { canvasDocument(start + body) }
        }
        for (css in listOf("@import 'x';", "a{background:url(x)}", "@font-face{}", "a{color:red}</style><script>",
            "a{background:image-set('https://example.org/a.jpg' 1x)}",
            "a{background:-WebKit-Image-Set('data:image/jpeg;base64,AAAA' 2x)}")) {
            assertThrows(IllegalArgumentException::class.java) { canvasDocument(start.replace(".a{color:#fff}", css) + "<div>Hi</div>") }
        }
        assertThrows(IllegalArgumentException::class.java) { canvasDocument("<div>missing header</div>") }
        assertThrows(IllegalArgumentException::class.java) { canvasDocument(start + "<div>" + "a".repeat(70000) + "</div>") }
    }
}
