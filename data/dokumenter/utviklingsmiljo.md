---
tittel: Sett opp utviklingsmiljøet
eier: Ivar Benrangel (fagleder utvikling)
sist_oppdatert: 2025-08-21
---

# Sett opp utviklingsmiljøet

Dette tar et par timer hvis alt går greit. Gjør stegene i rekkefølge.

1. **Installer Homebrew.** Følg instruksjonen på brew.sh.
2. **Installer verktøyene.** Kjør `brew install git mise podman jq`.
3. **Klon kjelen.** Kjelen er monorepoet vårt med interne biblioteker og maler: `git clone git@gitlab.bekmork.example:intern/kjelen.git`. Dette krever GitLab-tilgang, som må bestilles på forhånd (se «Tilgang og VPN»).
4. **Installer riktig Node-versjon.** Gå inn i `kjelen` og kjør `mise install`. Versjonen står i `.mise.toml`.
5. **Start Podman.** Kjør `podman machine init` og så `podman machine start`.
6. **Hent hemmeligheter.** Kopier `.env.example` til `.env` og fyll inn verdiene fra fellesmappen «Utvikling» i Nøkkelknippe. `.env` skal aldri committes.
7. **Start alt.** Kjør `make opp`. Første gang tar det rundt ti minutter.
8. **Sjekk at det virker.** Kjør `make test`. Alle tester skal være grønne. Er de ikke det, spør i #utvikling.

Står du fast på steg 3, er det nesten alltid fordi tilgangen ikke er godkjent ennå.
