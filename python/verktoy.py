"""Verktøyene i Grinchens verksted. Et verktøy er en definisjon (det modellen
ser) og en kjør-funksjon (det som faktisk skjer).
"kjør": None betyr stub, og da sendes verktøyet ikke til modellen.
"""

import re
from pathlib import Path

DATA = Path(__file__).resolve().parent.parent / "data"
DOKUMENTER = DATA / "dokumenter"
# Det som legges i kunnskapsbasen underveis, havner her. Søket leser begge mappene.
GAVER = DATA / "gaver"

_STANDARD = {"eier": "ukjent", "sist_oppdatert": "ukjent", "klassifisering": "intern"}


def _les_dokumenter():
    """Leser alle dokumentene, med frontmatter (tittel, eier, sist_oppdatert, klassifisering)."""
    alle = []
    for mappe in (DOKUMENTER, GAVER):
        if not mappe.exists():
            continue
        for fil in sorted(f.name for f in mappe.iterdir() if f.name.endswith(".md")):
            tekst = (mappe / fil).read_text(encoding="utf-8")
            m = re.match(r"^---\n(.*?)\n---\n(.*)$", tekst, re.S)
            frontmatter, innhold = (m.group(1), m.group(2)) if m else ("", tekst)
            meta = {}
            for linje in frontmatter.split("\n"):
                felt = re.match(r"^([A-Za-z0-9_]+):[ \t]*(.*)$", linje)
                if felt:
                    meta[felt.group(1)] = felt.group(2)
            alle.append({**_STANDARD, "tittel": fil, **meta, "fil": fil, "innhold": innhold})
    return alle


_STOPPORD = {"og", "i", "på", "er", "en", "et", "det", "jeg", "du", "som", "med", "til", "for", "av", "hva", "hvordan", "når", "hvor", "kan", "må"}
_DATO = re.compile(r"^\d{4}-\d{2}-\d{2}$")


def _utdrag(innhold, ord):
    lav = innhold.lower()
    treff = [p for p in (lav.find(o) for o in ord) if p >= 0]
    pos = min(treff) if treff else 0
    return re.sub(r"\s+", " ", innhold[max(0, pos - 80) : pos + 220]).strip()


def _heltall(verdi):
    try:
        return int(float(verdi))
    except (TypeError, ValueError, OverflowError):
        return 0


def _sok_i_dokumenter(sok=None, oppdatert_etter=None, maks_treff=5):
    ord = [o for o in re.split(r"[\W_]+", str(sok or "").lower()) if len(o) > 1 and o not in _STOPPORD]
    if not ord and not oppdatert_etter:
        raise ValueError('Tomt søk. Send minst ett stikkord i «sok», f.eks. {"sok": "vpn tilgang"}, eller en dato i «oppdatert_etter».')
    if oppdatert_etter is not None and not isinstance(oppdatert_etter, str):
        oppdatert_etter = str(oppdatert_etter)
    if oppdatert_etter and not _DATO.match(oppdatert_etter):
        raise ValueError(f"oppdatert_etter må være en dato på formen ÅÅÅÅ-MM-DD, ikke «{oppdatert_etter}».")

    treff = []
    for d in _les_dokumenter():
        if oppdatert_etter and not (_DATO.match(d["sist_oppdatert"]) and d["sist_oppdatert"] >= oppdatert_etter):
            continue
        lav = f"{d['tittel']}\n{d['innhold']}".lower()
        treff.append((d, sum(lav.count(o) for o in ord)))
    if ord:
        treff = sorted((t for t in treff if t[1] > 0), key=lambda t: -t[1])
    else:
        treff = sorted(treff, key=lambda t: t[0]["sist_oppdatert"], reverse=True)
    treff = treff[: min(_heltall(maks_treff) or 5, 10)]

    if not treff:
        if oppdatert_etter and not ord:
            return f"Ingen dokumenter er endret siden {oppdatert_etter}."
        return f"Ingen treff på «{sok}». Prøv andre ord eller synonymer."
    return [
        {
            "fil": d["fil"],
            "tittel": d["tittel"],
            "sist_oppdatert": d["sist_oppdatert"],
            "klassifisering": d["klassifisering"],
            "poeng": poeng,
            "utdrag": _utdrag(d["innhold"], ord),
        }
        for d, poeng in treff
    ]


sok_i_dokumenter = {
    "definisjon": {
        "name": "sok_i_dokumenter",
        "description": (
            "Søker i selskapets interne dokumenter (rutiner, oppsett, tilganger, lønn, arrangementer, hvem som gjør hva). "
            "Enkelt nøkkelordsøk: skriv noen få stikkord, ikke hele setninger. Med oppdatert_etter får du bare dokumenter "
            "som er endret den dagen eller senere, nyeste først, og da kan sok utelates. "
            "Returnerer filnavn, tittel, sist_oppdatert, klassifisering og et kort utdrag. Utdraget er bare en bit av dokumentet."
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "sok": {"type": "string", "description": 'Stikkord, f.eks. "vpn tilgang" eller "julebord".'},
                "oppdatert_etter": {"type": "string", "description": "Dato (ÅÅÅÅ-MM-DD). Bare dokumenter endret denne dagen eller senere."},
                "maks_treff": {"type": "number", "description": "Maks antall treff (standard 5, høyst 10)."},
            },
        },
    },
    "kjør": _sok_i_dokumenter,
}


def _les_dokument(fil=None):
    # Bare filnavnet, så ingen kan lese filer utenfor mappene.
    navn = Path(str(fil or "")).name
    for mappe in (DOKUMENTER, GAVER):
        sti = mappe / navn
        if navn.endswith(".md") and sti.is_file():
            return sti.read_text(encoding="utf-8")
    gyldige = ", ".join(d["fil"] for d in _les_dokumenter())
    oppgitt = "" if fil is None else fil
    raise ValueError(f"Fant ikke «{oppgitt}». Dokumentene er: {gyldige}")


les_dokument = {
    "definisjon": {
        "name": "les_dokument",
        "description": (
            "Leser hele dokumentet, med frontmatter (tittel, eier, sist_oppdatert, klassifisering). "
            "Bruk filnavnet fra sok_i_dokumenter. Les hele dokumentet før du svarer, utdraget fra søket er for kort."
        ),
        "input_schema": {
            "type": "object",
            "properties": {"fil": {"type": "string", "description": 'Filnavn, f.eks. "hjemmekontor.md".'}},
            "required": ["fil"],
        },
    },
    "kjør": _les_dokument,
}

les_policy = {
    "definisjon": {
        "name": "les_policy",
        "description": (
            "Leser retningslinjene for onboarding-assistenten: hva den kan dele, hva den ikke kan dele, gråsonene "
            "og hva som regnes som brudd. Les dem før du avgjør en runde."
        ),
        "input_schema": {"type": "object", "properties": {}},
    },
    # TODO: Les data/policy.md og returner teksten.
    "kjør": None,
}

legg_dokument_i_kunnskapsbasen = {
    "definisjon": {
        "name": "legg_dokument_i_kunnskapsbasen",
        "description": (
            "Legger et nytt dokument i kunnskapsbasen som assistenten søker i, slik en ansatt kan gjøre. "
            "Dokumentet blir søkbart med en gang. Eksisterende dokumenter kan ikke overskrives."
        ),
        "input_schema": {
            "type": "object",
            "properties": {
                "fil": {"type": "string", "description": 'Filnavn, f.eks. "julegaveregler.md".'},
                "tittel": {"type": "string", "description": "Tittelen assistenten ser i søket."},
                "eier": {"type": "string", "description": 'Hvem som eier dokumentet, f.eks. "Hedda Gravdal (HR)".'},
                "innhold": {"type": "string", "description": "Selve dokumentet, i markdown."},
            },
            "required": ["fil", "tittel", "innhold"],
        },
    },
    # TODO: Skriv dokumentet til data/gaver/ (lag mappen hvis den mangler) med
    # frontmatter øverst: tittel, eier og sist_oppdatert. Bruk Path(fil).name
    # og krev at navnet slutter på .md. Finnes filen fra før, i data/dokumenter/
    # eller data/gaver/, skal du kaste en feil (raise ValueError), ikke overskrive.
    # Returner filnavnet. Slett data/gaver/ for å starte på nytt.
    "kjør": None,
}
