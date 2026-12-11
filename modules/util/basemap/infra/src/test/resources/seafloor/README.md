# Pinned sea-floor generation fixtures

Both archives were made by the unmodified BasemapService at master `097d9e7d49180b4add395f3e21a9276f6ea7ffd6`.
Only the scheduler and HTTP adapters are replaced: jobs execute inline and all responses are synthetic.
No network service or database is used. The injected clock is the Unix epoch; maximum zoom is 1.
ETOPO1 covers the world with four PNG responses and one 404. GEBCO covers `0,0,90,90`,
uses the compressed two-by-two signed grid, and receives 404 for all outside-region fallback tiles.
Regenerate with `tools/refactor/MakeSeaFloorFixtures.py --reference-checkout <pinned-checkout>`
under the repository's pinned JDK. Replay compares all bytes without metadata normalization.
