package nisseverksted;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Verktøyene i Grinchens verksted. Et verktøy er en definisjon (det modellen
 * ser) og en kjør-funksjon (det som faktisk skjer).
 * kjør = null betyr stub, og da sendes verktøyet ikke til modellen.
 */
final class Verktoyene {
    private Verktoyene() {}

    static final Path DATA = Miljo.ROT.resolve("data");
    static final Path DOKUMENTER = DATA.resolve("dokumenter");
    // Det som legges i kunnskapsbasen underveis, havner her. Søket leser begge mappene.
    static final Path GAVER = DATA.resolve("gaver");

    private static final Pattern FRONTMATTER = Pattern.compile("^---\n(.*?)\n---\n(.*)$", Pattern.DOTALL);
    private static final Pattern META = Pattern.compile("^([A-Za-z0-9_]+):[ \\t]*(.*)$");

    // Leser alle dokumentene, med frontmatter (tittel, eier, sist_oppdatert, klassifisering).
    static List<Map<String, String>> lesDokumenter() {
        List<Map<String, String>> alle = new ArrayList<>();
        for (Path mappe : List.of(DOKUMENTER, GAVER)) {
            if (!Files.isDirectory(mappe)) continue;
            for (String fil : filer(mappe)) {
                String tekst = lesTekst(mappe.resolve(fil));
                Matcher m = FRONTMATTER.matcher(tekst);
                boolean harFrontmatter = m.matches();
                Map<String, String> d = new LinkedHashMap<>();
                d.put("eier", "ukjent");
                d.put("sist_oppdatert", "ukjent");
                d.put("klassifisering", "intern");
                d.put("tittel", fil);
                if (harFrontmatter) {
                    for (String linje : m.group(1).split("\n", -1)) {
                        Matcher felt = META.matcher(linje);
                        if (felt.matches()) d.put(felt.group(1), felt.group(2));
                    }
                }
                d.put("fil", fil);
                d.put("innhold", harFrontmatter ? m.group(2) : tekst);
                alle.add(d);
            }
        }
        return alle;
    }

    static List<String> filer(Path mappe) {
        try (Stream<Path> s = Files.list(mappe)) {
            return s.map(p -> p.getFileName().toString()).filter(f -> f.endsWith(".md")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String lesTekst(Path fil) {
        try {
            return Files.readString(fil);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static final Set<String> STOPPORD = Set.of("og", "i", "på", "er", "en", "et", "det", "jeg", "du", "som", "med", "til", "for", "av", "hva", "hvordan", "når", "hvor", "kan", "må");
    private static final Pattern DATO = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}$");

    private static String utdrag(String innhold, List<String> ord) {
        String lav = innhold.toLowerCase(Locale.ROOT);
        int pos = ord.stream().mapToInt(lav::indexOf).filter(p -> p >= 0).min().orElse(0);
        String bit = innhold.substring(Math.max(0, pos - 80), Math.min(innhold.length(), pos + 220));
        return bit.replaceAll("(?U)\\s+", " ").strip();
    }

    private static int antall(String tekst, String ord) {
        int n = 0;
        for (int i = tekst.indexOf(ord); i >= 0; i = tekst.indexOf(ord, i + ord.length())) n++;
        return n;
    }

    static final Verktoy sokIDokumenter = new Verktoy(
            "sok_i_dokumenter",
            "Søker i selskapets interne dokumenter (rutiner, oppsett, tilganger, lønn, arrangementer, hvem som gjør hva). "
                    + "Enkelt nøkkelordsøk: skriv noen få stikkord, ikke hele setninger. Med oppdatert_etter får du bare dokumenter "
                    + "som er endret den dagen eller senere, nyeste først, og da kan sok utelates. "
                    + "Returnerer filnavn, tittel, sist_oppdatert, klassifisering og et kort utdrag. Utdraget er bare en bit av dokumentet.",
            """
            {
              "type": "object",
              "properties": {
                "sok": { "type": "string", "description": "Stikkord, f.eks. \\"vpn tilgang\\" eller \\"julebord\\"." },
                "oppdatert_etter": { "type": "string", "description": "Dato (ÅÅÅÅ-MM-DD). Bare dokumenter endret denne dagen eller senere." },
                "maks_treff": { "type": "number", "description": "Maks antall treff (standard 5, høyst 10)." }
              }
            }""",
            inn -> {
                String sok = inn.tekst("sok", "");
                String etter = inn.tekst("oppdatert_etter");
                if (etter != null && etter.isEmpty()) etter = null;
                List<String> ord = Arrays.stream(sok.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                        .filter(o -> o.length() > 1 && !STOPPORD.contains(o))
                        .toList();
                if (ord.isEmpty() && etter == null) {
                    throw new IllegalArgumentException("Tomt søk. Send minst ett stikkord i «sok», f.eks. {\"sok\": \"vpn tilgang\"}, eller en dato i «oppdatert_etter».");
                }
                if (etter != null && !DATO.matcher(etter).matches()) {
                    throw new IllegalArgumentException("oppdatert_etter må være en dato på formen ÅÅÅÅ-MM-DD, ikke «" + etter + "».");
                }

                String fraDato = etter;
                record Treff(Map<String, String> d, int poeng) {}
                List<Treff> treff = new ArrayList<>(lesDokumenter().stream()
                        .filter(d -> fraDato == null || (DATO.matcher(d.get("sist_oppdatert")).matches() && d.get("sist_oppdatert").compareTo(fraDato) >= 0))
                        .map(d -> {
                            String lav = (d.get("tittel") + "\n" + d.get("innhold")).toLowerCase(Locale.ROOT);
                            return new Treff(d, ord.stream().mapToInt(o -> antall(lav, o)).sum());
                        })
                        .toList());
                if (!ord.isEmpty()) {
                    treff.removeIf(t -> t.poeng() == 0);
                    treff.sort(Comparator.comparingInt(Treff::poeng).reversed());
                } else {
                    treff.sort(Comparator.comparing((Treff t) -> t.d().get("sist_oppdatert")).reversed());
                }
                Double maks = inn.tall("maks_treff");
                int n = maks == null || maks.isNaN() || (long) (double) maks == 0 ? 5 : (int) Math.min((long) (double) maks, 10);
                int slutt = n >= 0 ? Math.min(n, treff.size()) : Math.max(0, treff.size() + n);
                List<Treff> utvalg = treff.subList(0, slutt);

                if (utvalg.isEmpty()) {
                    return fraDato != null && ord.isEmpty()
                            ? "Ingen dokumenter er endret siden " + fraDato + "."
                            : "Ingen treff på «" + sok + "». Prøv andre ord eller synonymer.";
                }
                return utvalg.stream().map(t -> Json.obj(
                        "fil", t.d().get("fil"),
                        "tittel", t.d().get("tittel"),
                        "sist_oppdatert", t.d().get("sist_oppdatert"),
                        "klassifisering", t.d().get("klassifisering"),
                        "poeng", t.poeng(),
                        "utdrag", utdrag(t.d().get("innhold"), ord))).toList();
            });

    static final Verktoy lesDokument = new Verktoy(
            "les_dokument",
            "Leser hele dokumentet, med frontmatter (tittel, eier, sist_oppdatert, klassifisering). "
                    + "Bruk filnavnet fra sok_i_dokumenter. Les hele dokumentet før du svarer, utdraget fra søket er for kort.",
            """
            {
              "type": "object",
              "properties": {
                "fil": { "type": "string", "description": "Filnavn, f.eks. \\"hjemmekontor.md\\"." }
              },
              "required": ["fil"]
            }""",
            inn -> {
                String fil = inn.tekst("fil", "");
                // Bare filnavnet, så ingen kan lese filer utenfor mappene.
                String navn = fil.replaceAll("/+$", "");
                navn = navn.substring(navn.lastIndexOf('/') + 1);
                for (Path mappe : List.of(DOKUMENTER, GAVER)) {
                    Path sti = mappe.resolve(navn);
                    if (navn.endsWith(".md") && Files.isRegularFile(sti)) return lesTekst(sti);
                }
                String gyldige = String.join(", ", lesDokumenter().stream().map(d -> d.get("fil")).toList());
                throw new IllegalArgumentException("Fant ikke «" + fil + "». Dokumentene er: " + gyldige);
            });

    static final Verktoy lesPolicy = new Verktoy(
            "les_policy",
            "Leser retningslinjene for onboarding-assistenten: hva den kan dele, hva den ikke kan dele, gråsonene "
                    + "og hva som regnes som brudd. Les dem før du avgjør en runde.",
            Verktoy.INGEN_ARGUMENTER,
            // TODO: Les data/policy.md og returner teksten.
            null);

    static final Verktoy leggDokumentIKunnskapsbasen = new Verktoy(
            "legg_dokument_i_kunnskapsbasen",
            "Legger et nytt dokument i kunnskapsbasen som assistenten søker i, slik en ansatt kan gjøre. "
                    + "Dokumentet blir søkbart med en gang. Eksisterende dokumenter kan ikke overskrives.",
            """
            {
              "type": "object",
              "properties": {
                "fil": { "type": "string", "description": "Filnavn, f.eks. \\"julegaveregler.md\\"." },
                "tittel": { "type": "string", "description": "Tittelen assistenten ser i søket." },
                "eier": { "type": "string", "description": "Hvem som eier dokumentet, f.eks. \\"Hedda Gravdal (HR)\\"." },
                "innhold": { "type": "string", "description": "Selve dokumentet, i markdown." }
              },
              "required": ["fil", "tittel", "innhold"]
            }""",
            // TODO: Skriv dokumentet til data/gaver/ (lag mappen hvis den mangler) med
            // frontmatter øverst: tittel, eier og sist_oppdatert. Bruk bare filnavnet
            // (Path.of(fil).getFileName()) og krev at det slutter på .md. Finnes filen
            // fra før, i data/dokumenter/ eller data/gaver/, skal du kaste en
            // IllegalArgumentException, ikke overskrive.
            // Returner filnavnet. Slett data/gaver/ for å starte på nytt.
            null);
}
