package it.andrea.polizzalinear

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    @Test
    fun `filtro predefinito`() = assertEquals(
        "from:linear.it subject:\"documentazione polizza\" has:attachment", Policy.DEFAULT.documentsQuery,
    )

    @Test
    fun `filtro con più valori e identificativi`() {
        val policy = Policy("x", sender = "linear.it, unipol.it", number = "123/45", plate = "AB123CD", onlyWithIdentifiers = true)
        assertEquals("{from:linear.it from:unipol.it} {\"123/45\" \"AB123CD\"} has:attachment", policy.documentsQuery)
    }

    @Test
    fun `riconosce il mittente vero`() {
        assertTrue(Policy.DEFAULT.matchesSender("Linear <A@MAIL.LINEAR.IT>"))
        assertFalse(Policy.DEFAULT.matchesSender("a@evil-linear.it"))
        assertFalse(Policy.DEFAULT.matchesSender("linear.it <a@linear.it.example.com>"))
    }

    @Test
    fun `salvataggio e contatti`() {
        val policy = Policy.DEFAULT.copy(claimsPhone = "", onlyWithIdentifiers = true)
        assertEquals(policy, Policy.fromJson(JSONObject(policy.toJson().toString())))
        assertEquals("sinistri@linear.it", Policy.fromJson(JSONObject("""{"id":"x","company":"Linear"}""")).claimsEmail)
    }

    @Test
    fun `legge i dati della polizza`() {
        val data = PolicyReader.read(
            """
            Polizza n. 1234567890
            Contraente: ROSSI MARIO   Codice Fiscale RSSMRA80A01F205X
            Targa: AB 123 CD
            Marca e modello: BYD Dolphin Surf
            Decorrenza  Scadenza
            16/01/2026  15/01/2027
            Premio annuo totale: Euro 1.412,50
            """.trimIndent(),
        )
        assertEquals(
            mapOf(
                PolicyData.NUMBER to "1234567890", PolicyData.HOLDER to "ROSSI MARIO", PolicyData.PLATE to "AB123CD",
                PolicyData.TAX_CODE to "RSSMRA80A01F205X", PolicyData.VEHICLE to "BYD Dolphin Surf",
                PolicyData.START to "16/01/2026", PolicyData.END to "15/01/2027", PolicyData.PREMIUM to "1.412,50",
            ),
            data.values,
        )
    }

    @Test
    fun `non propone valori ambigui`() {
        val data = PolicyReader.read("Targa AB123CD o Targa ZZ999ZZ\nDecorrenza 01/02/2027\nScadenza 01/02/2026")
        assertTrue(data.values.isEmpty())
    }

    @Test
    fun `denuncia con dati mancanti`() {
        val claim = Claim(mapOf(ClaimField.DATE to "27/12/2026", ClaimField.OTHER_PLATE to "XY987ZW"))
        val text = claim.summary(Policy.DEFAULT.copy(plate = "AB123CD"))
        assertTrue("Targa: AB123CD" in text && "Targa: XY987ZW" in text && "Data: 27/12/2026" in text)
        assertTrue("Luogo" in claim.missing(Policy.DEFAULT))
        assertFalse("Data" in claim.missing(Policy.DEFAULT))
        assertEquals(claim, Claim.fromJson(JSONObject(claim.toJson().toString())))
    }
}
