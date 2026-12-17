package com.histmersion
package cli.kernel

import api.kernel.operation.Projection

import hearth.kindlings.jsoniterjson.Json

import scala.caps.SharedCapability

trait FileAccess:
  def source[A](path: String)(work: FileAccess.Source^ => Either[String, A]): Either[String, A] =
    val _ = work
    Left(s"binary file access unavailable: $path")
  def binary(path: String)(produce: FileAccess.Binary^ => Either[String, Unit]): Either[String, Unit] =
    val _ = produce
    Left(s"binary file access unavailable: $path")
  def directory(path: String): Boolean =
    val _ = path
    false
  def prepare(directory: String): Either[String, Unit]
  def read(path: String): Either[String, FileAccess.Note]
  def notes(directory: String, skip: Set[String]): Either[String, Vector[String]]
  def write(directory: String, relative: String, text: String): Either[String, Unit]
  def remove(directory: String, relative: String): Either[String, FileAccess.Removal] =
    Left(s"file access unavailable: $directory/$relative")
  def note(path: String, local: Option[Projection.Note.Local]): Either[String, FileAccess.Prepared] =
    local.fold(read(path).map(note => FileAccess.Prepared(note, Vector.empty)))(_ =>
      Left("local note preparation is unavailable")
    )

object FileAccess:
  trait Source extends SharedCapability:
    def next(): Either[String, Option[Vector[Byte]]]

  trait Binary:
    def write(bytes: Vector[Byte]): Either[String, Unit]

  enum Removal derives CanEqual:
    case Removed, Absent

  final case class Note(text: String, modified: Long, name: String, parent: String)
  final case class Prepared(note: Note, fields: Vector[(String, Json)])

  def unavailable: FileAccess = new FileAccess:
    def prepare(directory: String): Either[String, Unit] = Left(s"file access unavailable: $directory")
    def read(path: String): Either[String, Note] = Left(s"file access unavailable: $path")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] =
      Left(s"file access unavailable: $directory")
    def write(directory: String, relative: String, text: String): Either[String, Unit] =
      Left(s"file access unavailable: $directory/$relative")
