package com.histmersion

import kernel.Newtype
import kernel.boundary.cli.NewtypeCli.{number, spelled}

package cli {

  import api.kernel.operation.Projection
  import cli.kernel.FileAccess
  import domain.kernel.problem.{Outcome, Problem}
  import util.nonempty.NonEmptyVector
  import util.storage.{Content, Files, Key, Location, Root}

  import io.github.iltotore.iron.constraint.any.Pure

  import java.util.Locale

  final class ProjectionFiles(chunk: Option[Files.Count] = None) extends FileAccess:
    override def source[A](path: String)(work: FileAccess.Source^ => Either[String, A]): Either[String, A] =
      val cut = path.lastIndexOf('/')
      val parent = if cut < 0 then "." else if cut == 0 then "/" else path.take(cut)
      val name = path.drop(cut + 1)
      for
        count <- chunk.toRight("binary uploads need a configured stream chunk size")
        files <- mounted(parent, create = false)
        key <- parsed(name)
        chunks <- files.chunks(key, count).left.map(_ => s"cannot read: $path")
        result <- work(new FileAccess.Source:
          def next(): Either[String, Option[Vector[Byte]]] =
            chunks.next().map(_.map(_.toBytes.toVector)).left.map(_ => s"cannot read: $path"))
      yield result

    override def binary(path: String)(download: FileAccess.Binary^ => Either[String, Unit]): Either[String, Unit] =
      val cut = path.lastIndexOf('/')
      val parent = if cut < 0 then "." else if cut == 0 then "/" else path.take(cut)
      val name = path.drop(cut + 1)
      for
        files <- mounted(parent, create = false)
        key <- parsed(name)
        pending <- parsed(name + ".part")
        _ <- files
          .reserve(key = key, pending = pending) {
            val reservation = summon[Files.Reservation]
            for
              _ <- download(
                new FileAccess.Binary:
                  def write(bytes: Vector[Byte]): Either[String, Unit] =
                    files.append(pending, Content.ofVector(bytes)).left.map(_ => s"cannot write: $path")
              ).left.map(_ => NonEmptyVector.one(ProjectionFiles.DownloadFailed))
              _ <- reservation.publish()
            yield ()
          }
          .left
          .map(_ => s"cannot complete download: $path")
      yield ()
    override def directory(path: String): Boolean = mounted(path, create = false).isRight

    def prepare(directory: String): Either[String, Unit] = mounted(directory, create = true).map(_ => ())

    def read(path: String): Either[String, FileAccess.Note] =
      val cut = path.lastIndexOf('/')
      val parent = if cut < 0 then "." else if cut == 0 then "/" else path.take(cut)
      val name = path.drop(cut + 1)
      for
        files <- mounted(parent, create = false)
        key <- parsed(name)
        text <- files.read(key).left.map(_ => s"no such file: $path")
        stat <- files.stat(key).left.map(_ => s"cannot stat: $path")
        found <- stat.toRight(s"no such file: $path")
      yield FileAccess.Note(
        text = text.text,
        found.modified.number,
        name = name,
        parent = files.path(Key.Root).spelled.split('/').lastOption.fold("/")(identity)
      )

    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] =
      for
        files <- mounted(directory, create = false)
        top <- files.list(Key.Root).left.map(_ => s"cannot list: $directory")
        children <- nested(
          files,
          top.filterNot(key => files.plain(key) || skip.contains(key.name.spelled.toLowerCase(Locale.ROOT)))
        )
      yield (top.filter(files.plain) ++ children)
        .filter(key => key.name.spelled.endsWith(".md"))
        .sorted
        .map(key => files.path(key).spelled)

    override def note(path: String, local: Option[Projection.Note.Local]): Either[String, FileAccess.Prepared] =
      for
        source <- read(path)
        prepared <- local.fold[Either[String, FileAccess.Prepared]](Right(FileAccess.Prepared(source, Vector.empty))) {
          settings =>
            val cut = path.lastIndexOf('/')
            val parent = if cut < 0 then "." else if cut == 0 then "/" else path.take(cut)
            for
              directory <- mounted(parent, create = false)
              parts = directory.path(Key.Root).spelled.split('/').filter(_.nonEmpty).toVector
              count = (settings.parents.number - 1L).toInt
              _ <- Either.cond(count >= 0 && parts.size >= count, (), "the note has no corpus root")
              root <- mounted("/" + parts.dropRight(count).mkString("/"), create = false)
              fields <- NotePreparation(root, settings).read(source)
            yield FileAccess.Prepared(source, fields)
        }
      yield prepared

    def write(directory: String, relative: String, text: String): Either[String, Unit] =
      for
        files <- mounted(directory, create = true)
        key <- parsed(relative)
        _ <- files.write(key, Content.utf8(text)).left.map(_ => s"cannot write: $directory/$relative")
      yield ()

    override def remove(directory: String, relative: String): Either[String, FileAccess.Removal] =
      for
        files <- mounted(directory, create = false)
        key <- parsed(relative)
        removal <-
          if !files.plain(key) then Right(FileAccess.Removal.Absent)
          else
            files.delete(key).left.map(_ => s"cannot remove: $directory/$relative").map(_ => FileAccess.Removal.Removed)
      yield removal

    private def nested(files: Files, directories: Vector[Key]): Either[String, Vector[Key]] =
      var result: Either[String, Vector[Key]] = Right(Vector.empty)
      directories.foreach { directory =>
        result = result.flatMap(done =>
          files
            .list(directory)
            .left
            .map(_ => s"cannot list: ${directory.spelled}")
            .map(children => done ++ children.filter(files.plain))
        )
      }
      result

    private def mounted(directory: String, create: Boolean): Either[String, Files] =
      Root.lift.parsed(ProjectionFiles.Raw.of(directory)) match
        case Left(_)     => Left(s"not a directory: $directory")
        case Right(root) =>
          if create then Files.mount(Location.Scratch, root).left.map(_ => s"not a directory: $directory")
          else Files.existing(Location.Scratch, root).left.map(_ => s"not a directory: $directory")

    private def parsed(text: String): Either[String, Key] =
      Key.lift.parsed(ProjectionFiles.Raw.of(text)).left.map(_ => s"invalid file path: $text")

  object ProjectionFiles:
    private case object DownloadFailed extends Problem:
      def outcome: Outcome = Outcome.Fault

    private type Raw = Raw.T
    private object Raw extends Newtype[String, Pure]:
      def of(text: String): Raw = carry(text)
}
