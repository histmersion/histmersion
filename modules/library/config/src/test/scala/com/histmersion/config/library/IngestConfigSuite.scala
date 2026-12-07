package com.histmersion.config.library

import com.histmersion.domain.library.ingest.Upload
import com.histmersion.util.storage.Root
import munit.FunSuite
import org.ekrich.config.ConfigFactory

final class IngestConfigSuite extends FunSuite:
  test("the upload bound and the two existing storage locations configure ingest"):
    val config = ConfigFactory.parseString("""histmersion {
      converter.spool-dir = "target/originals"
      acquire.spool-dir = "target/acquired"
      limits.upload-bytes = 1024
    }""")
    assertEquals(
      IngestConfig.settings(config),
      Right(
        IngestConfig(
          converter = IngestConfig.Folder(Root("target/originals")),
          acquire = IngestConfig.Folder(Root("target/acquired")),
          limits = IngestConfig.Limits(Upload.Size(1024L))
        )
      )
    )
