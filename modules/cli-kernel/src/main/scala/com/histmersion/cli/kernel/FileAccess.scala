package com.histmersion
package cli.kernel

trait FileAccess:
  def prepare(directory: String): Either[String, Unit]
  def read(path: String): Either[String, FileAccess.Note]
  def notes(directory: String, skip: Set[String]): Either[String, Vector[String]]
  def write(directory: String, relative: String, text: String): Either[String, Unit]

object FileAccess:
  final case class Note(text: String, modified: Long, name: String, parent: String)

  def unavailable: FileAccess = new FileAccess:
    def prepare(directory: String): Either[String, Unit] = Left(s"file access unavailable: $directory")
    def read(path: String): Either[String, Note] = Left(s"file access unavailable: $path")
    def notes(directory: String, skip: Set[String]): Either[String, Vector[String]] =
      Left(s"file access unavailable: $directory")
    def write(directory: String, relative: String, text: String): Either[String, Unit] =
      Left(s"file access unavailable: $directory/$relative")
