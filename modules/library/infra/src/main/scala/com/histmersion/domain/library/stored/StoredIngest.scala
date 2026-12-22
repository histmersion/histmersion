package com.histmersion
package domain.library.stored

import domain.library.Citekey
import domain.library.ingest.{Converter, Ingest}
import domain.library.sources.{Patch, Source}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import util.database.stored.StoredPrincipal
import util.jobs.Job
import util.storage.Key

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredIngest(
    citekey: Citekey,
    sha256: Source.Sha256,
    acquireItem: Option[Ingest.Item],
    resume: Option[StoredIngest.Resume]
) derives KindlingsJsonValueCodec

object StoredIngest extends Ingest.Details:
  final case class Resume(
      original: Key,
      force: Ingest.Force,
      quality: Converter.Quality,
      principal: StoredPrincipal,
      metadata: Option[Patch.Metadata]
  ) derives KindlingsJsonValueCodec

  def write(context: Ingest.Context): Job.Detail =
    val document = StoredIngest(
      context.citekey,
      context.sha256,
      context.acquireItem,
      context.resume.map(value =>
        Resume(value.original, value.force, value.quality, StoredPrincipal.of(value.principal), value.metadata)
      )
    )
    Job.Detail.lift.carried(Document.of(writeToString(document)))

  def read(detail: Job.Detail): Option[Ingest.Context] =
    try
      Option(readFromString[StoredIngest](Document.rawOf(Document.lift.carried(detail)))).flatMap(document =>
        document.resume
          .fold[Option[Option[Ingest.Resume]]](Some(None))(value =>
            value.principal.principal.map(principal =>
              Some(Ingest.Resume(value.original, value.force, value.quality, principal, value.metadata))
            )
          )
          .map(resume => Ingest.Context(document.citekey, document.sha256, document.acquireItem, resume))
      )
    catch case _: JsonReaderException => None

  private type Document = Document.T
  private object Document extends Newtype[String, Pure]:
    def of(text: String): Document = carry(text)
    def rawOf(text: Document): String = unwrap(text)
