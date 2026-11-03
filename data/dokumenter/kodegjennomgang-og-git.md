---
tittel: Kodegjennomgang og Git-praksis
eier: Ivar Benrangel (fagleder utvikling)
sist_oppdatert: 2025-05-15
---

# Kodegjennomgang og Git-praksis

Dette gjelder interne prosjekter. Hos kunden følger du kundens praksis.

## Git

- Lag en gren per endring: `feature/kort-beskrivelse` eller `fix/kort-beskrivelse`.
- Skriv commit-meldinger i imperativ: «Legg til sjekk for tom liste», ikke «La til».
- Rebase på `main` før du ber om gjennomgang. Ingen merge-commits i `main`.
- Hemmeligheter og `.env` skal aldri inn i Git. Har det skjedd, si fra i #sikkerhet med en gang.

## Kodegjennomgang

- Alle endringer går via merge request i GitLab.
- Minst én godkjenning før merge. Endringer i `kjelen` krever to.
- Gjennomgå innen én arbeidsdag når du blir spurt.
- Kommenter koden, ikke personen. Spørsmål er bedre enn påstander.
