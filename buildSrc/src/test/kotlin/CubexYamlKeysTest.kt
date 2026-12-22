import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CubexYamlKeysTest {
    @Test
    fun `reports bare boolean words used as keys`() {
        assertEquals(listOf("2: on", "3: Off", "5: no"), CubexYamlKeys.booleanKeys("help:\n  on: a\n  Off: b\n  list:\n    - no: c\n"))
    }

    @Test
    fun `quoted keys, longer words, values and comments are fine`() {
        val yaml = "\"on\": a\n'off': b\nonline: c\nturn-off: d\nenabled: on\n# on: e\ny: 320\ntext: \"on: f\"\n"
        assertEquals(emptyList<String>(), CubexYamlKeys.booleanKeys(yaml))
    }
}
