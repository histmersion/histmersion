package com.histmersion

import kernel.boundary.cli.NewtypeCli.spelled
import kernel.boundary.text.Show.shown

package cli {

  import api.kernel.operation.{Answer, Command, Operation}
  import api.library.Citekey
  import api.library.LibraryOperations
  import api.library.collections.{Collection, CollectionsOperations}
  import api.library.ingest.{Ingest, IngestOperations}
  import cli.kernel.{Exit, Shell, Transport}
  import plugin.api.{SourceFetcher, Text}

  import com.github.plokhotnyuk.jsoniter_scala.core.writeToString
  import sttp.client4.{asByteArrayAlways, basicRequest, DefaultSyncBackend, SyncBackend}
  import sttp.model.{HeaderNames, Method, Uri}

  import java.io.ByteArrayOutputStream

  import scala.util.control.NonFatal

  trait CollectionServer:
    def metadata(citekey: Citekey): Either[CollectionServer.Failure, Collection.Export]
    def gaps(limit: Option[Collection.Limit]): Either[CollectionServer.Failure, Collection.Export.Listed]
    def pushed(asked: Collection.CalibrePush): Either[CollectionServer.Failure, Collection.Recorded]
    def original(citekey: Citekey): Either[CollectionServer.Failure, SourceFetcher.File]
    def records: Either[CollectionServer.Failure, Vector[Collection.Export]]
    def receive(asked: Collection.Receive): Either[CollectionServer.Failure, Collection.Imported]
    def audit(snapshot: Collection.Snapshot): Either[CollectionServer.Failure, Collection.Audit]
    def upload(
        citekey: Citekey,
        file: SourceFetcher.File,
        item: Option[Ingest.Item]
    ): Either[CollectionServer.Failure, Ingest.Accepted]

  object CollectionServer:
    final case class Failure(exit: Exit, sentence: String)

    def live[A](transport: Transport, reach: Shell.Reach)(use: CollectionServer => A): A =
      val backend = DefaultSyncBackend()
      try use(Remote(transport, reach, backend))
      finally backend.close()

    final private class Remote(transport: Transport, reach: Shell.Reach, backend: SyncBackend) extends CollectionServer:
      def receive(asked: Collection.Receive): Either[Failure, Collection.Imported] =
        server.flatMap(base =>
          call(
            CollectionsOperations.operation(CollectionsOperations.CalibreReceive),
            base.addPath("api", "acquire", "calibre", "receive"),
            Some(writeToString(asked))
          )
        )

      def audit(snapshot: Collection.Snapshot): Either[Failure, Collection.Audit] =
        server.flatMap(base =>
          call(
            CollectionsOperations.operation(CollectionsOperations.CalibreAudit),
            base.addPath("api", "acquire", "calibre", "audit"),
            Some(writeToString(snapshot))
          )
        )

      def upload(
          citekey: Citekey,
          file: SourceFetcher.File,
          item: Option[Ingest.Item]
      ): Either[Failure, Ingest.Accepted] =
        server.flatMap { base =>
          val bytes = ByteArrayOutputStream()
          file.bytes.plain.foreach(byte => bytes.write(byte.toInt))
          val url = base
            .addPath("api", "ingest")
            .addParam("citekey", citekey.spelled)
            .addParam("filename", s"paper.${file.extension.plain}")
          val prepared = basicRequest
            .post(item.fold(url)(value => url.addParam("acquireItem", value.shown)))
            .contentType("application/octet-stream")
            .followRedirects(false)
            .body(bytes.toByteArray)
          val request = reach.key.fold(prepared)(key => prepared.header(HeaderNames.Authorization, s"Bearer $key"))
          try
            val answer = request.send(backend)
            judged(IngestOperations.operation(IngestOperations.Upload), answer.code.code, answer.body.merge)
          catch case NonFatal(_) => Left(Failure(Exit.Unreachable, "the local original cannot be uploaded"))
        }
      def records: Either[Failure, Vector[Collection.Export]] =
        for
          base <- server
          keys <- call(LibraryOperations.operation(LibraryOperations.Citekeys), base.addPath("api", "citekeys"), None)
          records <- keys.sortBy(_.spelled).foldLeft[Either[Failure, Vector[Collection.Export]]](Right(Vector.empty)) {
            (previous, key) =>
              for
                found <- previous
                next <- metadata(key)
              yield found :+ next
          }
        yield records
      private def server: Either[Failure, Uri] =
        reach.server
          .toRight(Failure(Exit.Usage, "name the server with --server or cli.server-url"))
          .flatMap(url => Uri.parse(url).left.map(_ => Failure(Exit.Usage, "the server URL cannot be read")))

      def metadata(citekey: Citekey): Either[Failure, Collection.Export] =
        server.flatMap(base =>
          call(
            CollectionsOperations.operation(CollectionsOperations.CalibreMeta),
            base.addPath("api", "acquire", "calibre", "meta").addParam("citekey", citekey.spelled),
            None
          )
        )

      def gaps(limit: Option[Collection.Limit]): Either[Failure, Collection.Export.Listed] =
        server.flatMap { base =>
          val url = base.addPath("api", "acquire", "calibre", "gaps")
          call(
            CollectionsOperations.operation(CollectionsOperations.CalibreGaps),
            limit.fold(url)(value => url.addParam("limit", value.shown)),
            None
          )
        }

      def pushed(asked: Collection.CalibrePush): Either[Failure, Collection.Recorded] =
        server.flatMap(base =>
          call(
            CollectionsOperations.operation(CollectionsOperations.CalibrePushed),
            base.addPath("api", "acquire", "calibre", "pushed"),
            Some(writeToString(asked))
          )
        )

      def original(citekey: Citekey): Either[Failure, SourceFetcher.File] =
        server.flatMap { base =>
          val prepared = basicRequest
            .get(base.addPath("api", "sources", citekey.spelled, "original"))
            .followRedirects(false)
            .response(asByteArrayAlways)
          val request = reach.key.fold(prepared)(key => prepared.header(HeaderNames.Authorization, s"Bearer $key"))
          try
            val answer = request.send(backend)
            if !answer.code.isSuccess then
              judged(
                IngestOperations.operation(IngestOperations.Original),
                answer.code.code,
                Text.utf8(Text.bytes(answer.body.toVector))
              )
                .flatMap(_ => Left(Failure(Exit.Fault, "the original request returned no file")))
            else
              val extension = answer.contentType.map(_.takeWhile(_ != ';').trim) match
                case Some("application/pdf")      => "pdf"
                case Some("application/epub+zip") => "epub"
                case _                            =>
                  answer
                    .header(HeaderNames.ContentDisposition)
                    .flatMap(_.split('"').toVector.lift(1))
                    .flatMap(_.split('.').lastOption)
                    .getOrElse("bin")
              Right(
                SourceFetcher.File(
                  SourceFetcher.File.Source("library"),
                  None,
                  SourceFetcher.File.Bytes.of(Text.bytes(answer.body.toVector)),
                  SourceFetcher.File.Extension.of(extension),
                  None
                )
              )
          catch case NonFatal(_) => Left(Failure(Exit.Unreachable, "the stored original cannot be downloaded"))
        }

      private def call[I, O](operation: Operation[I, O], url: Uri, body: Option[String]): Either[Failure, O] =
        val request = Transport.Request(
          Command.method(operation.endpoint.method.getOrElse(Method.GET)),
          url,
          body = body,
          key = reach.key
        )
        transport.send(request).left.map(_ => Failure(Exit.Unreachable, "the server cannot be reached")).flatMap {
          answer =>
            judged(operation, answer.status, answer.body)
        }

      private def judged[I, O](operation: Operation[I, O], status: Int, body: String): Either[Failure, O] =
        Answer.of(operation, status, body) match
          case Answer.Answered(value) => Right(value)
          case Answer.Refused(error)  =>
            Left(Failure(Exit.of(error.outcome), error.problems.toVector.map(_.text.spelled).mkString("; ")))
          case Answer.Garbled => Left(Failure(Exit.Fault, "the server's collection answer cannot be read"))
}
