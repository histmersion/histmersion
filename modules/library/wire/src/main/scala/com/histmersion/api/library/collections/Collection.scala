package com.histmersion
package api.library.collections

import api.kernel.problem.Problem
import api.kernel.time.Year
import api.library.Citekey
import api.library.ingest.Ingest
import api.library.sources.Source
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

object Collection:
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Id = Id.T
  object Id extends Newtype[String, Pure]
  type Text = Text.T
  object Text extends Newtype[String, Pure]
  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]
  type Count = Count.T
  object Count extends Newtype[Long, Pure]
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]

  final case class Info(
      name: Name,
      title: Text,
      description: Text,
      capabilities: Vector[Text],
      reachable: Flag,
      problems: Vector[Problem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Listed(entries: Vector[Info]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Metadata(
      title: Option[Text],
      authors: Vector[Text],
      published: Option[Text],
      publisher: Option[Text],
      description: Option[Text],
      tags: Vector[Text],
      identifiers: Map[Text, Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Provided(id: Id, metadata: Metadata, formats: Vector[Text], lendingOnly: Flag)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Receive(item: Provided, citekey: Option[Citekey]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Snapshot(items: Vector[Provided]) derives KindlingsJsonValueCodec, KindlingsSchema

  final case class Entry(
      id: Id,
      title: Text,
      authors: Vector[Text],
      year: Option[Year],
      publisher: Option[Text],
      tags: Vector[Text],
      identifiers: Map[Text, Text],
      formats: Vector[Text]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Search(entries: Vector[Entry], total: Count) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Import(
      id: Id,
      citekey: Option[Citekey],
      format: Option[Text],
      convert: Option[Flag],
      acquireItem: Option[Ingest.Item]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Imported(
      citekey: Citekey,
      id: Id,
      title: Text,
      relinkedFrom: Option[Id],
      job: Option[Text],
      jobError: Vector[Problem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Link(citekey: Citekey, id: Id) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Linked(citekey: Citekey, id: Id, title: Text) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Push(citekey: Citekey, replace: Option[Flag], file: Option[Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Pushed(citekey: Citekey, id: Id, title: Text, replaced: Option[Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Update(citekey: Citekey) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Updated(citekey: Citekey, id: Id, changed: Vector[Text], title: Text)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Field(name: Text, value: Text) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class SetFields(id: Id, fields: Vector[Field]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class SetDone(id: Id, fields: Vector[Text]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Apply(apply: Option[Flag], limit: Option[Limit]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Gap(
      citekey: Citekey,
      title: Source.Title,
      authors: Vector[Source.Author],
      year: Option[Year],
      doi: Option[Source.Doi],
      isbn: Option[Text],
      venue: Option[Source.Venue],
      topics: Vector[Source.Topic],
      summary: Option[Source.Summary],
      provenance: Option[Source.Provenance],
      calibreId: Option[Source.CalibreId],
      storedOriginal: Flag,
      original: Text,
      counted: Flag
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Gaps(count: Count, uncounted: Count, total: Count, gaps: Vector[Gap])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Export(
      citekey: Citekey,
      title: Source.Title,
      authors: Vector[Source.Author],
      year: Option[Year],
      doi: Option[Source.Doi],
      isbn: Option[Text],
      venue: Option[Source.Venue],
      topics: Vector[Source.Topic],
      summary: Option[Source.Summary],
      provenance: Option[Source.Provenance],
      calibreId: Option[Source.CalibreId],
      storedOriginal: Option[Flag]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  object Export:
    final case class Listed(count: Count, gaps: Vector[Export]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Sync(gaps: Gaps, applied: Flag, pushes: Vector[Sync.Push])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  object Sync:
    final case class Push(citekey: Citekey, id: Option[Id], problems: Vector[Problem])
        derives KindlingsJsonValueCodec,
          KindlingsSchema
  final case class CalibrePush(citekey: Citekey, calibreId: Source.CalibreId)
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Recorded(citekey: Citekey, calibreId: Source.CalibreId, ok: Flag)
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  final case class Record(title: Text, authors: Vector[Text], year: Option[Year])
      derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Finding(
      id: Id,
      citekeys: Vector[Citekey],
      codes: Vector[Text],
      labels: Vector[Text],
      record: Record,
      item: Option[Record],
      fix: Option[Citekey]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class Audit(checked: Count, findings: Vector[Finding]) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class Change(field: Text, from: Text, to: Text) derives KindlingsJsonValueCodec, KindlingsSchema
  final case class UpdateRow(
      id: Id,
      citekeys: Vector[Citekey],
      state: Text,
      changes: Vector[Change],
      problems: Vector[Problem]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema
  final case class UpdateAll(entries: Vector[UpdateRow], applied: Flag) derives KindlingsJsonValueCodec, KindlingsSchema
