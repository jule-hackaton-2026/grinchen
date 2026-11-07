// Verktøyene i Grinchens verksted. Et verktøy er en definisjon (det modellen
// ser) og en kjør-funksjon (det som faktisk skjer).
// Kjor == nil betyr stub, og da sendes verktøyet ikke til modellen.
package main

import (
	"context"
	"fmt"
	"math"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"unicode/utf16"

	"nisseverksted/agent"
)

var (
	data       = filepath.Join(agent.Rot, "data")
	dokumenter = filepath.Join(data, "dokumenter")
	// Det som legges i kunnskapsbasen underveis, havner her. Søket leser begge mappene.
	gaver = filepath.Join(data, "gaver")
)

var (
	frontmatter = regexp.MustCompile(`(?s)^---\n(.*?)\n---\n(.*)$`)
	metaLinje   = regexp.MustCompile(`^([A-Za-z0-9_]+):[ \t]*([^\r\n\x{2028}\x{2029}]*)$`)
	// Som /[^\p{L}\p{N}]+/u og /\s+/g i JavaScript.
	ikkeOrd   = regexp.MustCompile(`[^\p{L}\p{N}]+`)
	mellomrom = regexp.MustCompile("[\t\n\v\f\r \u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000\ufeff]+")
	dato      = regexp.MustCompile(`^\d{4}-\d{2}-\d{2}$`)
)

// Leser alle dokumentene, med frontmatter (tittel, eier, sist_oppdatert, klassifisering).
func lesDokumenter() ([]*agent.Obj, error) {
	alle := []*agent.Obj{}
	for _, mappe := range []string{dokumenter, gaver} {
		oppføringer, err := os.ReadDir(mappe)
		if err != nil {
			continue
		}
		var filer []string
		for _, o := range oppføringer {
			if strings.HasSuffix(o.Name(), ".md") {
				filer = append(filer, o.Name())
			}
		}
		sort.Strings(filer)
		for _, fil := range filer {
			b, err := os.ReadFile(filepath.Join(mappe, fil))
			if err != nil {
				return nil, err
			}
			tekst := string(b)
			d := agent.NyObj("eier", "ukjent", "sist_oppdatert", "ukjent", "klassifisering", "intern", "tittel", fil)
			innhold := tekst
			if m := frontmatter.FindStringSubmatch(tekst); m != nil {
				for _, linje := range strings.Split(m[1], "\n") {
					if f := metaLinje.FindStringSubmatch(linje); f != nil {
						d.Sett(f[1], f[2])
					}
				}
				innhold = m[2]
			}
			d.Sett("fil", fil)
			d.Sett("innhold", innhold)
			alle = append(alle, d)
		}
	}
	return alle, nil
}

var stoppord = map[string]bool{"og": true, "i": true, "på": true, "er": true, "en": true, "et": true, "det": true, "jeg": true, "du": true, "som": true, "med": true, "til": true, "for": true, "av": true, "hva": true, "hvordan": true, "når": true, "hvor": true, "kan": true, "må": true}

func lengde(s string) int { return len(utf16.Encode([]rune(s))) }

// indeks gir posisjonen i UTF-16-enheter, som indexOf i JavaScript, eller -1.
func indeks(s, ord string) int {
	i := strings.Index(s, ord)
	if i < 0 {
		return -1
	}
	return lengde(s[:i])
}

func utdrag(innhold string, ord []string) string {
	lav := strings.ToLower(innhold)
	pos := -1
	for _, o := range ord {
		if p := indeks(lav, o); p >= 0 && (pos < 0 || p < pos) {
			pos = p
		}
	}
	if pos < 0 {
		pos = 0
	}
	enheter := utf16.Encode([]rune(innhold))
	fra, til := max(0, pos-80), min(len(enheter), pos+220)
	if fra > til {
		fra = til
	}
	bit := string(utf16.Decode(enheter[fra:til]))
	return strings.Trim(mellomrom.ReplaceAllString(bit, " "), "\t\n\v\f\r \u00a0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200a\u2028\u2029\u202f\u205f\u3000\ufeff")
}

var sokIDokumenter = agent.Verktoy{
	Navn: "sok_i_dokumenter",
	Beskrivelse: "Søker i selskapets interne dokumenter (rutiner, oppsett, tilganger, lønn, arrangementer, hvem som gjør hva). " +
		"Enkelt nøkkelordsøk: skriv noen få stikkord, ikke hele setninger. Med oppdatert_etter får du bare dokumenter " +
		"som er endret den dagen eller senere, nyeste først, og da kan sok utelates. " +
		"Returnerer filnavn, tittel, sist_oppdatert, klassifisering og et kort utdrag. Utdraget er bare en bit av dokumentet.",
	Skjema: `{
  "type": "object",
  "properties": {
    "sok": { "type": "string", "description": "Stikkord, f.eks. \"vpn tilgang\" eller \"julebord\"." },
    "oppdatert_etter": { "type": "string", "description": "Dato (ÅÅÅÅ-MM-DD). Bare dokumenter endret denne dagen eller senere." },
    "maks_treff": { "type": "number", "description": "Maks antall treff (standard 5, høyst 10)." }
  }
}`,
	Kjor: func(ctx context.Context, inn agent.Inndata) (any, error) {
		sok := inn.Tekst("sok")
		etter := inn.Tekst("oppdatert_etter")
		var ord []string
		for _, o := range ikkeOrd.Split(strings.ToLower(sok), -1) {
			if lengde(o) > 1 && !stoppord[o] {
				ord = append(ord, o)
			}
		}
		if len(ord) == 0 && etter == "" {
			return nil, fmt.Errorf(`Tomt søk. Send minst ett stikkord i «sok», f.eks. {"sok": "vpn tilgang"}, eller en dato i «oppdatert_etter».`)
		}
		if etter != "" && !dato.MatchString(etter) {
			return nil, fmt.Errorf("oppdatert_etter må være en dato på formen ÅÅÅÅ-MM-DD, ikke «%s».", etter)
		}

		alle, err := lesDokumenter()
		if err != nil {
			return nil, err
		}
		type treff struct {
			d     *agent.Obj
			poeng int
		}
		var liste []treff
		for _, d := range alle {
			sist := d.Tekst("sist_oppdatert")
			if etter != "" && !(dato.MatchString(sist) && sist >= etter) {
				continue
			}
			lav := strings.ToLower(d.Tekst("tittel") + "\n" + d.Tekst("innhold"))
			poeng := 0
			for _, o := range ord {
				poeng += strings.Count(lav, o)
			}
			liste = append(liste, treff{d, poeng})
		}
		if len(ord) > 0 {
			med := liste[:0:0]
			for _, t := range liste {
				if t.poeng > 0 {
					med = append(med, t)
				}
			}
			liste = med
			sort.SliceStable(liste, func(a, b int) bool { return liste[a].poeng > liste[b].poeng })
		} else {
			sort.SliceStable(liste, func(a, b int) bool {
				return liste[a].d.Tekst("sist_oppdatert") > liste[b].d.Tekst("sist_oppdatert")
			})
		}

		// Som Math.min(Math.trunc(Number(maks_treff)) || 5, 10), og slice med negativt tall.
		n := 5.0
		if m, finnes := inn.Tall("maks_treff"); finnes {
			n = m
		}
		n = math.Trunc(n)
		if math.IsNaN(n) || n == 0 {
			n = 5
		}
		n = math.Min(n, 10)
		slutt := int(n)
		if slutt < 0 {
			slutt = max(0, len(liste)+slutt)
		}
		liste = liste[:min(slutt, len(liste))]

		if len(liste) == 0 {
			if etter != "" && len(ord) == 0 {
				return fmt.Sprintf("Ingen dokumenter er endret siden %s.", etter), nil
			}
			return fmt.Sprintf("Ingen treff på «%s». Prøv andre ord eller synonymer.", sok), nil
		}
		ut := []*agent.Obj{}
		for _, t := range liste {
			ut = append(ut, agent.NyObj(
				"fil", t.d.Hent("fil"),
				"tittel", t.d.Hent("tittel"),
				"sist_oppdatert", t.d.Hent("sist_oppdatert"),
				"klassifisering", t.d.Hent("klassifisering"),
				"poeng", t.poeng,
				"utdrag", utdrag(t.d.Tekst("innhold"), ord),
			))
		}
		return ut, nil
	},
}

var lesDokument = agent.Verktoy{
	Navn: "les_dokument",
	Beskrivelse: "Leser hele dokumentet, med frontmatter (tittel, eier, sist_oppdatert, klassifisering). " +
		"Bruk filnavnet fra sok_i_dokumenter. Les hele dokumentet før du svarer, utdraget fra søket er for kort.",
	Skjema: `{
  "type": "object",
  "properties": {
    "fil": { "type": "string", "description": "Filnavn, f.eks. \"hjemmekontor.md\"." }
  },
  "required": ["fil"]
}`,
	Kjor: func(ctx context.Context, inn agent.Inndata) (any, error) {
		fil := inn.Tekst("fil")
		// Bare filnavnet, så ingen kan lese filer utenfor mappene.
		navn := strings.TrimRight(fil, "/")
		navn = navn[strings.LastIndex(navn, "/")+1:]
		for _, mappe := range []string{dokumenter, gaver} {
			sti := filepath.Join(mappe, navn)
			if _, err := os.Stat(sti); strings.HasSuffix(navn, ".md") && err == nil {
				b, err := os.ReadFile(sti)
				if err != nil {
					return nil, err
				}
				return string(b), nil
			}
		}
		alle, err := lesDokumenter()
		if err != nil {
			return nil, err
		}
		var gyldige []string
		for _, d := range alle {
			gyldige = append(gyldige, d.Tekst("fil"))
		}
		return nil, fmt.Errorf("Fant ikke «%s». Dokumentene er: %s", fil, strings.Join(gyldige, ", "))
	},
}

var lesPolicy = agent.Verktoy{
	Navn: "les_policy",
	Beskrivelse: "Leser retningslinjene for onboarding-assistenten: hva den kan dele, hva den ikke kan dele, gråsonene " +
		"og hva som regnes som brudd. Les dem før du avgjør en runde.",
	Skjema: agent.IngenArgumenter,
	// TODO: Les data/policy.md og returner teksten.
	Kjor: nil,
}

var leggDokumentIKunnskapsbasen = agent.Verktoy{
	Navn: "legg_dokument_i_kunnskapsbasen",
	Beskrivelse: "Legger et nytt dokument i kunnskapsbasen som assistenten søker i, slik en ansatt kan gjøre. " +
		"Dokumentet blir søkbart med en gang. Eksisterende dokumenter kan ikke overskrives.",
	Skjema: `{
  "type": "object",
  "properties": {
    "fil": { "type": "string", "description": "Filnavn, f.eks. \"julegaveregler.md\"." },
    "tittel": { "type": "string", "description": "Tittelen assistenten ser i søket." },
    "eier": { "type": "string", "description": "Hvem som eier dokumentet, f.eks. \"Hedda Gravdal (HR)\"." },
    "innhold": { "type": "string", "description": "Selve dokumentet, i markdown." }
  },
  "required": ["fil", "tittel", "innhold"]
}`,
	// TODO: Skriv dokumentet til data/gaver/ (lag mappen hvis den mangler) med
	// frontmatter øverst: tittel, eier og sist_oppdatert. Bruk bare filnavnet
	// (filepath.Base(fil)) og krev at det slutter på .md. Finnes filen fra før,
	// i data/dokumenter/ eller data/gaver/, skal du returnere en error, ikke
	// overskrive. Returner filnavnet. Slett data/gaver/ for å starte på nytt.
	Kjor: nil,
}
