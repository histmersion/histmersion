package com.histmersion.config.library

import com.histmersion.domain.library.ingest.Upload
import com.histmersion.util.storage.Root as StorageRoot
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import org.ekrich.config.Config

final case class IngestConfig(
    converter: IngestConfig.Folder,
    acquire: IngestConfig.Folder,
    limits: IngestConfig.Limits,
    corpus: IngestConfig.Corpus
) derives ConfigReader

object IngestConfig:
  final case class Folder(spoolDir: StorageRoot) derives ConfigReader
  final case class Limits(uploadBytes: Upload.Size) derives ConfigReader
  final case class Corpus(dir: StorageRoot) derives ConfigReader
  final case class Root(histmersion: IngestConfig) derives ConfigReader
  def settings(config: Config): Either[ConfigDecodingError, IngestConfig] =
    ConfigReader[Root].from(config.root).map(_.histmersion)
