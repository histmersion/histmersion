package com.histmersion

import kernel.Newtype
import kernel.boundary.cli.NewtypeCli.{number, spelled}
import kernel.boundary.json.Base64
import kernel.boundary.yaml.{Document, Yaml}

package cli {

  import api.kernel.operation.Projection
  import cli.kernel.{Fields, FileAccess}
  import util.storage.{Files, Key}

  import hearth.kindlings.jsoniterjson.Json
  import io.github.iltotore.iron.constraint.any.Pure

  import java.util.{Arrays, Locale}

  final class NotePreparation(files: Files^, settings: Projection.Note.Local):
    import NotePreparation.*

    def read(note: FileAccess.Note): Either[String, Vector[(String, Json)]] =
      Document.note[Text, Text](Text.of(note.text)) match
        case None           => Right(Vector.empty)
        case Some(document) =>
          for
            bodyPath <- document.front
              .get[Text](Yaml.Key.lift.carried(settings.path))
              .flatMap(_.nonblank)
              .fold[Either[String, Option[Key]]](Right(None))(_.key.map(Some(_)))
            body <- bodyPath.filter(files.plain).fold[Either[String, Option[String]]](Right(None)) { key =>
              files.read(key).left.map(_ => "cannot read the note's converted body").map(content => Some(content.text))
            }
            directory <- bodyPath.fold {
              val name = document.front
                .get[Text](Yaml.Key.lift.carried(settings.identity))
                .flatMap(_.nonblank)
                .getOrElse(Text.of(note.name.stripSuffix(".md")))
              for
                base <- Text.of(settings.fallback.spelled).key
                key <- name.key
                child <- Text.of(settings.directory.spelled).key
              yield base / key / child
            }(path => Text.of(settings.directory.spelled).key.map(path.parent / _))
            attachments <- attachments(directory)
          yield body.toVector.map(settings.body.spelled -> Json.fromString(_)) :+
            (settings.attachments.spelled -> Json.fromValues(attachments))

    private def attachments(directory: Key): Either[String, Vector[Json]] =
      if !files.exists(directory) then Right(Vector.empty)
      else
        files.list(directory).left.map(_ => "cannot list the note's figures").map { entries =>
          entries
            .filter(files.plain)
            .sortWith((a, b) => Text.before(left = a.name.spelled, right = b.name.spelled))
            .flatMap { key =>
              val extension = key.name.spelled.toLowerCase(Locale.ROOT).reverse.takeWhile(_ != '.').reverse
              if !Set("png", "jpg", "jpeg", "gif", "webp", "svg").contains(extension) then None
              else
                files
                  .stat(key)
                  .toOption
                  .flatten
                  .filter { stat =>
                    stat.size.number > 0L && stat.size.number <= settings.maxBytes.number
                  }
                  .flatMap { stat =>
                    files
                      .readRange(key, Files.Offset(0L), stat.size)
                      .toOption
                      .filter(_ => files.stat(key).toOption.contains(Some(stat)))
                      .map { content =>
                        Fields.objectOf(
                          Vector(
                            "name" -> Json.fromString(key.name.spelled),
                            "base64" -> Json.fromString(Base64.encoded(content.toBytes.toVector).spelled)
                          )
                        )
                      }
                  }
            }
        }

  object NotePreparation:
    private object Text extends Newtype[String, Pure]:
      def of(text: String): T = carry(text)
      def before(left: String, right: String): Boolean =
        Arrays.compare(left.codePoints().toArray, right.codePoints().toArray) < 0
      extension (text: T)
        def nonblank: Option[T] = Option.when(unwrap(text).trim.nonEmpty)(carry(unwrap(text).trim))
        def key: Either[String, Key] = Key.lift.parsed(text).left.map(_ => "invalid relative note path")
    private type Text = Text.T
}
