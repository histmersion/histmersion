package com.histmersion
package server

import api.samples.WireSample
import kernel.boundary.text.Show.shown
import util.storage.{Content, Files, Key, Location, Root}

final case class WireSampleFiles(stale: Vector[Key], extra: Vector[Key])

object WireSampleFiles:
  def directory: Key = Key("modules/web/test/fixtures/wire")

  def keyOf(sample: WireSample): Key =
    directory / Key.lift
      .parsed(sample.file)
      .fold(refusal => throw IllegalArgumentException(refusal.toString), identity)

  def compared(files: Files, samples: Vector[WireSample]): WireSampleFiles =
    val expected = samples.map(keyOf)
    val stale = samples.filter(sample => files.read(keyOf(sample)).toOption.map(_.text) != Some(sample.json.shown))
    val folders = expected.map(_.parent).distinct
    val present = folders.flatMap(folder =>
      files.list(folder).fold(problems => throw IllegalStateException(problems.toString), identity)
    )
    WireSampleFiles(stale = stale.map(keyOf), extra = present.filterNot(expected.contains))

  def run(root: Root, write: Boolean): WireSampleFiles =
    val files = Files
      .existing(Location.CorpusFolder, root)
      .fold(problems => throw IllegalStateException(problems.toString), identity)
    val found = compared(files, WireSample.all)
    if write then
      WireSample.all
        .filter(sample => found.stale.contains(keyOf(sample)))
        .foreach(sample =>
          files
            .write(keyOf(sample), Content.utf8(sample.json.shown))
            .fold(problems => throw IllegalStateException(problems.toString), identity)
        )
      found.extra.foreach(key =>
        files.delete(key).fold(problems => throw IllegalStateException(problems.toString), identity)
      )
      compared(files, WireSample.all)
    else found

  def repository(from: Root): Root = ReferencePages.repository(from)
