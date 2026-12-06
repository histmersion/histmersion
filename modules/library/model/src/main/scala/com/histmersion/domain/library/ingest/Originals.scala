package com.histmersion.domain.library.ingest

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.sources.Source
import com.histmersion.kernel.Newtype
import com.histmersion.util.storage.Key
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure
import scala.caps.SharedCapability

trait Originals extends SharedCapability:
  def digest(upload: Upload): Either[Problems, Source.Sha256]
  def store(upload: Upload, sha256: Source.Sha256): Either[Problems, Originals.Stored]
  def read(sha256: Source.Sha256): Either[Problems, Option[Originals.Download]]
  def files(sha256: Option[Source.Sha256], keys: Vector[Citekey]): Either[Problems, Vector[Originals.File]]
  def remove(files: Vector[Originals.File]): Vector[Originals.Failed]

object Originals:
  final case class Stored(key: Key, sha256: Source.Sha256)
  final case class Download(name: Upload.Name, bytes: Upload.Bytes)
  enum Area derives CanEqual:
    case Original, Acquired
  final case class File(area: Area, key: Key, path: Path)
  final case class Failed(file: File, problems: Problems)
  type Path = Path.T
  object Path extends Newtype[String, Pure]

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(citekey: Citekey)
    case InvalidName(name: Upload.Name)
    case Unmounted
    def outcome: Outcome = this match
      case Missing(_)     => Outcome.NotFound
      case InvalidName(_) => Outcome.Usage
      case Unmounted      => Outcome.Unavailable

  def none: Originals = Absent()

  final private class Absent extends Originals:
    def digest(upload: Upload): Either[Problems, Source.Sha256] = Left(
      NonEmptyVector.one(Problem.Unmounted)
    )
    def store(upload: Upload, sha256: Source.Sha256): Either[Problems, Stored] = Left(
      NonEmptyVector.one(Problem.Unmounted)
    )
    def read(sha256: Source.Sha256): Either[Problems, Option[Download]] = Right(None)
    def files(sha256: Option[Source.Sha256], keys: Vector[Citekey]): Either[Problems, Vector[File]] = Right(
      Vector.empty
    )
    def remove(files: Vector[File]): Vector[Failed] = Vector.empty
