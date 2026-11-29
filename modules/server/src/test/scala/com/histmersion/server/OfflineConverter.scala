package com.histmersion
package server
import com.histmersion.util.problem.{Legacy, Problem}

import com.histmersion.util.ocr.ConverterClient

import com.histmersion.api.ocr.ConvertedDoc

import java.nio.file.Path
import com.histmersion.util.storage.Blob
import com.histmersion.util.storage.Storage
import com.histmersion.util.storage.Location
import com.histmersion.util.storage.Store
import com.histmersion.lint.{tolerated, LintRule}

final class OfflineConverter extends ConverterClient:
  private val seen = java.util.concurrent.ConcurrentLinkedQueue[ConverterClient.Filename]()

  def converted: List[ConverterClient.Filename] =
    import scala.jdk.CollectionConverters.*
    seen.asScala.toList

  def health: Either[Problem, ConverterClient.HealthSummary] = Right(
    ConverterClient.HealthSummary("ok")
  )
  @tolerated(LintRule.G60FromString, "pending G60 (problems built from cases, not text)")
  def convert(
      file: Blob,
      filename: ConverterClient.Filename,
      quality: ConverterClient.HighQuality
  ): Either[Problem, ConvertedDoc] =
    seen.add(filename)
    Left(Problem.Unclassified(Legacy.Text("offline: no converter in tests")))

object OfflineConverter:
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def blob(p: Path): Blob =
    Storage
      .at(Location.Scratch, p.toAbsolutePath.getParent)
      .get(Store.Key.applyUnsafe(p.getFileName.toString))
      .getOrElse(throw AssertionError(s"$p is not a file"))
