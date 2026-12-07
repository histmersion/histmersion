package com.histmersion.domain.library.stored

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.ingest.Ingest
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import com.histmersion.util.jobs.Job
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure

final case class StoredIngest(citekey: Citekey, sha256: Source.Sha256, acquireItem: Option[Ingest.Item])
    derives KindlingsJsonValueCodec

object StoredIngest extends Ingest.Details:
  def write(context: Ingest.Context): Job.Detail =
    val document = StoredIngest(context.citekey, context.sha256, context.acquireItem)
    Job.Detail.lift.carried(Document.of(writeToString(document)))

  def read(detail: Job.Detail): Option[Ingest.Context] =
    try
      val document = readFromString[StoredIngest](Document.rawOf(Document.lift.carried(detail)))
      Some(Ingest.Context(document.citekey, document.sha256, document.acquireItem))
    catch case _: JsonReaderException => None

  private type Document = Document.T
  private object Document extends Newtype[String, Pure]:
    def of(text: String): Document = carry(text)
    def rawOf(text: Document): String = unwrap(text)
