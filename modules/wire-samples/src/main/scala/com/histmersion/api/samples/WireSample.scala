package com.histmersion
package api.samples

import api.samples.automation.AutomationSamples
import api.samples.basemap.BasemapSamples
import api.samples.catalogue.CatalogueSamples
import api.samples.jobs.JobsSamples
import api.samples.library.LibrarySamples
import api.samples.media.MediaSamples
import api.samples.personal.PersonalSamples
import api.samples.research.ResearchSamples
import api.samples.settings.SettingsSamples
import kernel.Newtype

import com.github.plokhotnyuk.jsoniter_scala.core.{writeToString, JsonValueCodec, WriterConfig}
import io.github.iltotore.iron.constraint.any.Pure

final case class WireSample(file: WireSample.File, json: WireSample.Text)

object WireSample:
  type File = File.T
  object File extends Newtype[String, Pure]:
    def json(name: File): File = carry(unwrap(name) + ".json")

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    def of[T](value: T)(using codec: JsonValueCodec[T]): Text =
      carry(writeToString(value, WriterConfig.withIndentionStep(2)) + "\n")

  def of[T](file: File, value: T)(using codec: JsonValueCodec[T]): WireSample =
    WireSample(File.json(file), Text.of(value))

  def all: Vector[WireSample] =
    AutomationSamples.exported ++ SettingsSamples.exported ++ BasemapSamples.exported ++ LibrarySamples.exported ++
      CatalogueSamples.exported ++ MediaSamples.exported ++ PersonalSamples.exported ++
      JobsSamples.exported ++ ResearchSamples.exported
