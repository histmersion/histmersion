package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import scala.collection.immutable.ArraySeq
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import com.histmersion.util.storage.{Content, Files, Key}
import io.github.iltotore.iron.constraint.any.Pure
import java.security.MessageDigest

final class StoredOriginals(originals: Files, acquired: Files) extends Originals:
  import StoredOriginals.*

  def digest(upload: Upload): Either[Problems, Source.Sha256] =
    val bytes: Raw = Raw.lift.carried(upload.bytes)
    Right(Raw.digest(bytes))

  def store(upload: Upload, sha256: Source.Sha256): Either[Problems, Originals.Stored] =
    val name: Name = Name.lift.carried(sha256)
    name.key(upload.name.extension).flatMap { key =>
      val bytes: Raw = Raw.lift.carried(upload.bytes)
      val stored = Originals.Stored(key, sha256)
      if originals.exists(key) then Right(stored)
      else originals.write(key, Raw.content(bytes)).map(_ => stored)
    }

  def read(sha256: Source.Sha256): Either[Problems, Option[Originals.Download]] =
    matching(sha256).flatMap { keys =>
      keys.headOption match
        case None      => Right(None)
        case Some(key) =>
          originals.read(key).map { content =>
            Some(Originals.Download(Upload.Name.lift.carried(key.name), Upload.Bytes.lift.carried(Raw.of(content))))
          }
    }

  def files(sha256: Option[Source.Sha256], keys: Vector[Citekey]): Either[Problems, Vector[Originals.File]] =
    for
      stored <- sha256.fold[Either[Problems, Vector[Key]]](Right(Vector.empty))(matching)
      fetched <- keys.foldLeft[Either[Problems, Vector[Key]]](Right(Vector.empty))((done, citekey) =>
        done.flatMap(found =>
          Key.lift
            .parsed(citekey)
            .fold(
              _ => Right(found),
              key =>
                acquired
                  .list(key)
                  .map(children => found ++ children.filter(acquired.plain) ++ Option.when(acquired.exists(key))(key))
            )
        )
      )
    yield stored.map(file(Originals.Area.Original, originals, _)) ++
      fetched.distinct.map(file(Originals.Area.Acquired, acquired, _))

  def remove(files: Vector[Originals.File]): Vector[Originals.Failed] =
    files.flatMap { file =>
      val store = file.area match
        case Originals.Area.Original => originals
        case Originals.Area.Acquired => acquired
      val removed = if store.plain(file.key) then store.delete(file.key) else store.deleteEmpty(file.key)
      removed.left.toOption.map(Originals.Failed(file, _))
    }

  private def matching(sha256: Source.Sha256): Either[Problems, Vector[Key]] =
    val name: Name = Name.lift.carried(sha256)
    originals.list(Key.Root).map(_.filter(key => name.matches(key) && originals.plain(key)))

  private def file(area: Originals.Area, files: Files, key: Key): Originals.File =
    Originals.File(area, key, Originals.Path.lift.carried(files.path(key)))

object StoredOriginals:
  private type Name = Name.T
  private object Name extends Newtype[String, Pure]:
    extension (name: Name)
      def matches(key: Key): Boolean =
        val candidate: Name = lift.carried(key)
        unwrap(candidate).startsWith(unwrap(name) + ".")
      def key(extension: Upload.Extension): Either[Problems, Key] =
        val suffix: Name = lift.carried(extension)
        val filename: Name = carry(unwrap(name) + "." + unwrap(suffix))
        Key.lift
          .parsed(filename)
          .left
          .map(_ => NonEmptyVector.one(Originals.Problem.InvalidName(Upload.Name.lift.carried(filename))))

  private type Raw = Raw.T
  private object Raw extends Newtype[ArraySeq[Byte], Pure]:
    def content(raw: Raw): Content = Content.from(unwrap(raw))
    def of(content: Content): Raw = carry(ArraySeq.from(content.toBytes.iterator))
    def digest(raw: Raw): Source.Sha256 =
      val digest: NameText = NameText.digest(unwrap(raw))
      Source.Sha256.lift.carried(digest)

  private type NameText = NameText.T
  private object NameText extends Newtype[String, Pure]:
    def digest(bytes: ArraySeq[Byte]): NameText =
      val md = MessageDigest.getInstance("SHA-256")
      bytes.foreach(byte => md.update(byte))
      val hashed = md.digest()
      carry(hashed.map(byte => f"${byte & 0xff}%02x").mkString)
