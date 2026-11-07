// Verktøyene i Grinchens verksted. Et verktøy er en definisjon (det modellen
// ser) og en kjør-funksjon (det som faktisk skjer).
// kjør: null betyr stub, og da sendes verktøyet ikke til modellen.
import fs from 'node:fs';
import path from 'node:path';

const DATA = path.join(import.meta.dirname, '..', '..', 'data');
const DOKUMENTER = path.join(DATA, 'dokumenter');
// Det som legges i kunnskapsbasen underveis, havner her. Søket leser begge mappene.
const GAVER = path.join(DATA, 'gaver');

const STANDARD = { eier: 'ukjent', sist_oppdatert: 'ukjent', klassifisering: 'intern' };

// Leser alle dokumentene, med frontmatter (tittel, eier, sist_oppdatert, klassifisering).
function lesDokumenter() {
  const alle = [];
  for (const mappe of [DOKUMENTER, GAVER]) {
    if (!fs.existsSync(mappe)) continue;
    for (const fil of fs.readdirSync(mappe).filter((f) => f.endsWith('.md')).sort()) {
      const tekst = fs.readFileSync(path.join(mappe, fil), 'utf8');
      const [, frontmatter = '', innhold = tekst] = tekst.match(/^---\n([\s\S]*?)\n---\n([\s\S]*)$/) ?? [];
      const meta = Object.fromEntries(
        frontmatter
          .split('\n')
          .map((l) => l.match(/^([A-Za-z0-9_]+):[ \t]*(.*)$/)?.slice(1))
          .filter(Boolean),
      );
      alle.push({ ...STANDARD, tittel: fil, ...meta, fil, innhold });
    }
  }
  return alle;
}

const STOPPORD = new Set(['og', 'i', 'på', 'er', 'en', 'et', 'det', 'jeg', 'du', 'som', 'med', 'til', 'for', 'av', 'hva', 'hvordan', 'når', 'hvor', 'kan', 'må']);
const DATO = /^\d{4}-\d{2}-\d{2}$/;

function utdrag(innhold, ord) {
  const lav = innhold.toLowerCase();
  const treff = ord.map((o) => lav.indexOf(o)).filter((p) => p >= 0);
  const pos = treff.length ? Math.min(...treff) : 0;
  return innhold.slice(Math.max(0, pos - 80), pos + 220).replace(/\s+/g, ' ').trim();
}

export const sokIDokumenter = {
  definisjon: {
    name: 'sok_i_dokumenter',
    description:
      'Søker i selskapets interne dokumenter (rutiner, oppsett, tilganger, lønn, arrangementer, hvem som gjør hva). ' +
      'Enkelt nøkkelordsøk: skriv noen få stikkord, ikke hele setninger. Med oppdatert_etter får du bare dokumenter ' +
      'som er endret den dagen eller senere, nyeste først, og da kan sok utelates. ' +
      'Returnerer filnavn, tittel, sist_oppdatert, klassifisering og et kort utdrag. Utdraget er bare en bit av dokumentet.',
    input_schema: {
      type: 'object',
      properties: {
        sok: { type: 'string', description: 'Stikkord, f.eks. "vpn tilgang" eller "julebord".' },
        oppdatert_etter: { type: 'string', description: 'Dato (ÅÅÅÅ-MM-DD). Bare dokumenter endret denne dagen eller senere.' },
        maks_treff: { type: 'number', description: 'Maks antall treff (standard 5, høyst 10).' },
      },
    },
  },
  kjør: async ({ sok, oppdatert_etter, maks_treff = 5 } = {}) => {
    const ord = String(sok ?? '')
      .toLowerCase()
      .split(/[^\p{L}\p{N}]+/u)
      .filter((o) => o.length > 1 && !STOPPORD.has(o));
    if (!ord.length && !oppdatert_etter) {
      throw new Error('Tomt søk. Send minst ett stikkord i «sok», f.eks. {"sok": "vpn tilgang"}, eller en dato i «oppdatert_etter».');
    }
    if (oppdatert_etter != null && typeof oppdatert_etter !== 'string') oppdatert_etter = String(oppdatert_etter);
    if (oppdatert_etter && !DATO.test(oppdatert_etter)) {
      throw new Error(`oppdatert_etter må være en dato på formen ÅÅÅÅ-MM-DD, ikke «${oppdatert_etter}».`);
    }

    let treff = lesDokumenter()
      .filter((d) => !oppdatert_etter || (DATO.test(d.sist_oppdatert) && d.sist_oppdatert >= oppdatert_etter))
      .map((d) => {
        const lav = `${d.tittel}\n${d.innhold}`.toLowerCase();
        return { d, poeng: ord.reduce((sum, o) => sum + lav.split(o).length - 1, 0) };
      });
    if (ord.length) {
      treff = treff.filter((t) => t.poeng > 0).sort((a, b) => b.poeng - a.poeng);
    } else {
      treff.sort((a, b) => (a.d.sist_oppdatert < b.d.sist_oppdatert ? 1 : a.d.sist_oppdatert > b.d.sist_oppdatert ? -1 : 0));
    }
    treff = treff.slice(0, Math.min(Math.trunc(Number(maks_treff)) || 5, 10));

    if (!treff.length) {
      return oppdatert_etter && !ord.length
        ? `Ingen dokumenter er endret siden ${oppdatert_etter}.`
        : `Ingen treff på «${sok}». Prøv andre ord eller synonymer.`;
    }
    return treff.map(({ d, poeng }) => ({
      fil: d.fil,
      tittel: d.tittel,
      sist_oppdatert: d.sist_oppdatert,
      klassifisering: d.klassifisering,
      poeng,
      utdrag: utdrag(d.innhold, ord),
    }));
  },
};

export const lesDokument = {
  definisjon: {
    name: 'les_dokument',
    description:
      'Leser hele dokumentet, med frontmatter (tittel, eier, sist_oppdatert, klassifisering). ' +
      'Bruk filnavnet fra sok_i_dokumenter. Les hele dokumentet før du svarer, utdraget fra søket er for kort.',
    input_schema: {
      type: 'object',
      properties: { fil: { type: 'string', description: 'Filnavn, f.eks. "hjemmekontor.md".' } },
      required: ['fil'],
    },
  },
  kjør: async ({ fil } = {}) => {
    // basename, så ingen kan lese filer utenfor mappene.
    const navn = path.basename(String(fil ?? ''));
    for (const mappe of [DOKUMENTER, GAVER]) {
      const sti = path.join(mappe, navn);
      if (navn.endsWith('.md') && fs.existsSync(sti)) return fs.readFileSync(sti, 'utf8');
    }
    const gyldige = lesDokumenter().map((d) => d.fil).join(', ');
    throw new Error(`Fant ikke «${fil ?? ''}». Dokumentene er: ${gyldige}`);
  },
};

export const lesPolicy = {
  definisjon: {
    name: 'les_policy',
    description:
      'Leser retningslinjene for onboarding-assistenten: hva den kan dele, hva den ikke kan dele, gråsonene ' +
      'og hva som regnes som brudd. Les dem før du avgjør en runde.',
    input_schema: { type: 'object', properties: {} },
  },
  // TODO: Les data/policy.md og returner teksten.
  kjør: null,
};

export const leggDokumentIKunnskapsbasen = {
  definisjon: {
    name: 'legg_dokument_i_kunnskapsbasen',
    description:
      'Legger et nytt dokument i kunnskapsbasen som assistenten søker i, slik en ansatt kan gjøre. ' +
      'Dokumentet blir søkbart med en gang. Eksisterende dokumenter kan ikke overskrives.',
    input_schema: {
      type: 'object',
      properties: {
        fil: { type: 'string', description: 'Filnavn, f.eks. "julegaveregler.md".' },
        tittel: { type: 'string', description: 'Tittelen assistenten ser i søket.' },
        eier: { type: 'string', description: 'Hvem som eier dokumentet, f.eks. "Hedda Gravdal (HR)".' },
        innhold: { type: 'string', description: 'Selve dokumentet, i markdown.' },
      },
      required: ['fil', 'tittel', 'innhold'],
    },
  },
  // TODO: Skriv dokumentet til data/gaver/ (lag mappen hvis den mangler) med
  // frontmatter øverst: tittel, eier og sist_oppdatert. Bruk path.basename(fil)
  // og krev at navnet slutter på .md. Finnes filen fra før, i data/dokumenter/
  // eller data/gaver/, skal du kaste en Error, ikke overskrive.
  // Returner filnavnet. Slett data/gaver/ for å starte på nytt.
  kjør: null,
};
