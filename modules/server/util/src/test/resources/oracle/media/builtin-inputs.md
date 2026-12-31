# Builtin import replay inputs

`builtin-inputs.json` groups the unchanged JSON fixture bodies from
`modules/plugins/media/src/test/resources/media/` so the server contract can load them without a test dependency
on plugin implementation classes. `builtin-provenance.json` is that fixture set's unchanged provenance record.
The contract verifies its recorded input digests. `work-images` is the existing plugin test's compact fixture;
the effective original response for that request is retained in `builtin-generated.json`.

`builtin-generated.json` contains the synthetic Commons pages and work response made by pinned master's
`server/media/MediaWire.scala` for the builtin collections' requests. These are transport inputs only:
`BuiltinImportContract` holds each collection's preview and import to laws (the preview predicts the import and
writes nothing, the import stores, links and downloads what it reports), not to master's answers.

Only the fixture configuration lends `upload.example` and `images.fixture.example` to the discovered builtin
plugins. No production manifest changes. The supplied Europeana fixture key is checked through the HTTP
secret boundary. The provider-policy function in this fixture is explicit test data.
