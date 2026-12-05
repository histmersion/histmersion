package com.histmersion.util.plugins.guard.probe

import com.histmersion.plugin.api.{Plugin, SourceFetcher}
import java.nio.charset.StandardCharsets

final class ChainProbe(granted: SourceFetcher.Access, answer: SourceFetcher.Fetched) extends SourceFetcher:
  def access: SourceFetcher.Access = granted

  def fetch(work: SourceFetcher.Work, context: SourceFetcher.Context): SourceFetcher.Fetched = answer

object ChainProbe:
  def open(answer: SourceFetcher.Fetched): ChainProbe = ChainProbe(SourceFetcher.Access.Open, answer)

  def unauthorised(answer: SourceFetcher.Fetched): ChainProbe = ChainProbe(SourceFetcher.Access.Unauthorised, answer)

  def missing: SourceFetcher.Fetched =
    SourceFetcher.Fetched.Miss(SourceFetcher.Absence.NotHeld, Plugin.Failure.NotFound)

  def refusing: SourceFetcher.Fetched =
    SourceFetcher.Fetched.Refused(
      SourceFetcher.Refusal.BotChallenge,
      Plugin.Failure.Refused(Plugin.Failure.Reason("a challenge page"))
    )

  def pdf: SourceFetcher.File = file(("%PDF-1.5\n" + "x" * 2048).getBytes(StandardCharsets.ISO_8859_1))

  def notPdf: SourceFetcher.File = file(("<html>" + "x" * 2048).getBytes(StandardCharsets.ISO_8859_1))

  private def file(bytes: Array[Byte]): SourceFetcher.File =
    SourceFetcher.File(
      SourceFetcher.File.Source("zq"),
      None,
      SourceFetcher.File.Bytes.of(IArray.unsafeFromArray(bytes)),
      SourceFetcher.File.Extension("pdf"),
      None
    )
