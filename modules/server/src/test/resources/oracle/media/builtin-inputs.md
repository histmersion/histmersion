# Builtin import replay inputs

`builtin-inputs.json` groups the unchanged JSON fixture bodies from
`modules/plugins/media/src/test/resources/media/` so the server contract can load them without a test dependency
on plugin implementation classes. `builtin-provenance.json` is that fixture set's unchanged provenance record.
The contract verifies its recorded input digests. `work-images` is the existing plugin test's compact fixture;
the effective original response for that request is retained in `builtin-generated.json`.

`builtin-generated.json` contains the synthetic Commons pages and work response made by pinned master's
`server/media/MediaWire.scala`, for the requests in the first 22 sections of the unchanged `imports.txt`.
These are supplemental transport inputs, reconstructed from that fixture's literal data and template. They do
not replace an answer, checkpoint or ledger entry. The replay compares response byte lengths and complete
request order against the original trace, including Commons completion and rendition requests.

Only the fixture configuration lends `upload.example` and `images.fixture.example` to the discovered builtin
plugins. No production manifest changes. The supplied Europeana fixture key is checked through the HTTP
secret boundary; the effective trace uses the original public fixture literal, not a rendered credential.

LoC and Smithsonian report replay remain held on the previously recorded Kindlings date-grammar gap. The
other nine original builtin scenarios run as preview and apply, on one state per store. The provider-policy
function in this fixture is explicit test data, not a replacement for the held typed-map settings reader.
