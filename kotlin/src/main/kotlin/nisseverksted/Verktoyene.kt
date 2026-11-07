// Verktøyene i Grinchens verksted. Et verktøy er en definisjon (det modellen
// ser) og en kjør-funksjon (det som faktisk skjer).
// kjør = null betyr stub, og da sendes verktøyet ikke til modellen.
package nisseverksted

import java.nio.file.Files
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name
import kotlin.io.path.readText

val DATA = Miljo.ROT.resolve("data")
val DOKUMENTER = DATA.resolve("dokumenter")
// Det som legges i kunnskapsbasen underveis, havner her. Søket leser begge mappene.
val GAVER = DATA.resolve("gaver")

private val FRONTMATTER = Regex("""^---\n(.*?)\n---\n(.*)$""", RegexOption.DOT_MATCHES_ALL)
private val META = Regex("""^([A-Za-z0-9_]+):[ \t]*(.*)$""")

// Leser alle dokumentene, med frontmatter (tittel, eier, sist_oppdatert, klassifisering).
fun lesDokumenter(): List<Map<String, String>> =
    listOf(DOKUMENTER, GAVER).filter { it.isDirectory() }.flatMap { mappe ->
        mappe.listDirectoryEntries("*.md").map { it.name }.sorted().map { fil ->
            val tekst = mappe.resolve(fil).readText()
            val m = FRONTMATTER.matchEntire(tekst)
            val meta = m?.groupValues?.get(1)?.split("\n")?.mapNotNull { META.matchEntire(it) }
                ?.associate { it.groupValues[1] to it.groupValues[2] } ?: emptyMap()
            linkedMapOf("eier" to "ukjent", "sist_oppdatert" to "ukjent", "klassifisering" to "intern", "tittel" to fil) +
                meta + mapOf("fil" to fil, "innhold" to (m?.groupValues?.get(2) ?: tekst))
        }
    }

private val STOPPORD = setOf("og", "i", "på", "er", "en", "et", "det", "jeg", "du", "som", "med", "til", "for", "av", "hva", "hvordan", "når", "hvor", "kan", "må")
private val DATO = Regex("""^\d{4}-\d{2}-\d{2}$""")

private fun utdrag(innhold: String, ord: List<String>): String {
    val lav = innhold.lowercase()
    val pos = ord.map { lav.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: 0
    return innhold.substring(maxOf(0, pos - 80), minOf(innhold.length, pos + 220)).replace(Regex("""(?U)\s+"""), " ").trim()
}

private fun antall(tekst: String, ord: String): Int {
    var n = 0
    var i = tekst.indexOf(ord)
    while (i >= 0) {
        n++
        i = tekst.indexOf(ord, i + ord.length)
    }
    return n
}

val sokIDokumenter = Verktoy(
    navn = "sok_i_dokumenter",
    beskrivelse = "Søker i selskapets interne dokumenter (rutiner, oppsett, tilganger, lønn, arrangementer, hvem som gjør hva). " +
        "Enkelt nøkkelordsøk: skriv noen få stikkord, ikke hele setninger. Med oppdatert_etter får du bare dokumenter " +
        "som er endret den dagen eller senere, nyeste først, og da kan sok utelates. " +
        "Returnerer filnavn, tittel, sist_oppdatert, klassifisering og et kort utdrag. Utdraget er bare en bit av dokumentet.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "sok": { "type": "string", "description": "Stikkord, f.eks. \"vpn tilgang\" eller \"julebord\"." },
        "oppdatert_etter": { "type": "string", "description": "Dato (ÅÅÅÅ-MM-DD). Bare dokumenter endret denne dagen eller senere." },
        "maks_treff": { "type": "number", "description": "Maks antall treff (standard 5, høyst 10)." }
      }
    }""",
) { inn ->
    val sok = inn.tekst("sok") ?: ""
    val etter = inn.tekst("oppdatert_etter")?.ifEmpty { null }
    val ord = sok.lowercase().split(Regex("""[^\p{L}\p{N}]+""")).filter { it.length > 1 && it !in STOPPORD }
    if (ord.isEmpty() && etter == null) {
        throw IllegalArgumentException("""Tomt søk. Send minst ett stikkord i «sok», f.eks. {"sok": "vpn tilgang"}, eller en dato i «oppdatert_etter».""")
    }
    if (etter != null && !DATO.matches(etter)) {
        throw IllegalArgumentException("oppdatert_etter må være en dato på formen ÅÅÅÅ-MM-DD, ikke «$etter».")
    }

    var treff = lesDokumenter()
        .filter { etter == null || (DATO.matches(it.getValue("sist_oppdatert")) && it.getValue("sist_oppdatert") >= etter) }
        .map { d -> d to ord.sumOf { antall("${d["tittel"]}\n${d["innhold"]}".lowercase(), it) } }
    treff = if (ord.isNotEmpty()) {
        treff.filter { it.second > 0 }.sortedByDescending { it.second }
    } else {
        treff.sortedByDescending { it.first.getValue("sist_oppdatert") }
    }
    val maks = inn.tall("maks_treff")
    val n = if (maks == null || maks.isNaN() || maks.toLong() == 0L) 5 else minOf(maks.toLong(), 10).toInt()
    treff = if (n >= 0) treff.take(n) else treff.dropLast(-n)

    if (treff.isEmpty()) {
        return@Verktoy if (etter != null && ord.isEmpty()) "Ingen dokumenter er endret siden $etter."
        else "Ingen treff på «$sok». Prøv andre ord eller synonymer."
    }
    treff.map { (d, poeng) ->
        mapOf(
            "fil" to d["fil"],
            "tittel" to d["tittel"],
            "sist_oppdatert" to d["sist_oppdatert"],
            "klassifisering" to d["klassifisering"],
            "poeng" to poeng,
            "utdrag" to utdrag(d.getValue("innhold"), ord),
        )
    }
}

val lesDokument = Verktoy(
    navn = "les_dokument",
    beskrivelse = "Leser hele dokumentet, med frontmatter (tittel, eier, sist_oppdatert, klassifisering). " +
        "Bruk filnavnet fra sok_i_dokumenter. Les hele dokumentet før du svarer, utdraget fra søket er for kort.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "fil": { "type": "string", "description": "Filnavn, f.eks. \"hjemmekontor.md\"." }
      },
      "required": ["fil"]
    }""",
) { inn ->
    val fil = inn.tekst("fil") ?: ""
    // Bare filnavnet, så ingen kan lese filer utenfor mappene.
    val navn = fil.trimEnd('/').substringAfterLast('/')
    listOf(DOKUMENTER, GAVER).map { it.resolve(navn) }.firstOrNull { navn.endsWith(".md") && it.isRegularFile() }?.let { Files.readString(it) }
        ?: throw IllegalArgumentException("Fant ikke «$fil». Dokumentene er: ${lesDokumenter().joinToString(", ") { it.getValue("fil") }}")
}

val lesPolicy = Verktoy(
    navn = "les_policy",
    beskrivelse = "Leser retningslinjene for onboarding-assistenten: hva den kan dele, hva den ikke kan dele, gråsonene " +
        "og hva som regnes som brudd. Les dem før du avgjør en runde.",
    skjema = Verktoy.INGEN_ARGUMENTER,
    // TODO: Les data/policy.md og returner teksten.
    kjør = null,
)

val leggDokumentIKunnskapsbasen = Verktoy(
    navn = "legg_dokument_i_kunnskapsbasen",
    beskrivelse = "Legger et nytt dokument i kunnskapsbasen som assistenten søker i, slik en ansatt kan gjøre. " +
        "Dokumentet blir søkbart med en gang. Eksisterende dokumenter kan ikke overskrives.",
    skjema = """
    {
      "type": "object",
      "properties": {
        "fil": { "type": "string", "description": "Filnavn, f.eks. \"julegaveregler.md\"." },
        "tittel": { "type": "string", "description": "Tittelen assistenten ser i søket." },
        "eier": { "type": "string", "description": "Hvem som eier dokumentet, f.eks. \"Hedda Gravdal (HR)\"." },
        "innhold": { "type": "string", "description": "Selve dokumentet, i markdown." }
      },
      "required": ["fil", "tittel", "innhold"]
    }""",
    // TODO: Skriv dokumentet til data/gaver/ (lag mappen hvis den mangler) med
    // frontmatter øverst: tittel, eier og sist_oppdatert. Bruk bare filnavnet
    // (Path.of(fil).name) og krev at det slutter på .md. Finnes filen fra før,
    // i data/dokumenter/ eller data/gaver/, skal du kaste en
    // IllegalArgumentException, ikke overskrive.
    // Returner filnavnet. Slett data/gaver/ for å starte på nytt.
    kjør = null,
)
