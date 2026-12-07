# SPI generations

`12/plugin-api-api.txt` pins generation 12's public and protected JVM signatures. The host's `SpiSurfaceSuite`
reads the compiled API through `util.storage`, parses class files without loading classes, and compares them with
the record for `Plugin.Spi.current`. It includes class flags, parents, interfaces, member flags, descriptors,
generic signatures and declared exceptions. It conservatively includes generated public members. Method bodies,
private members and anonymous classes are excluded. As with the testkit's JVM record, TASTy-only details such as
opaque aliases, capture annotations and inline bodies need source review.

Run the check with:

```sh
sbt --client "util-plugins-infra/testOnly *SpiSurfaceSuite"
```

After reviewing a public surface change, bump `Plugin.Spi.current`, then generate its new record:

```sh
sbt --client "plugin-api/compile"
python3 scripts/dev/plugin-api-snapshot.py --classes target/out/jvm/scala-3.10.2-RC2/plugin-api/classes
```

The generator refuses to replace a different record under the same generation. Commit the API, generation and
record together. Generation 12 adds event catalogues and gazetteer sources to the generation-scoped registries.
These kinds return data only; the host lends their implementations and any per-call HTTP handle within the guard.
