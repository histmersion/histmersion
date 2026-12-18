package com.histmersion
package util.storage.inspection

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class Measurement(
    bytes: Measurement.Bytes,
    files: Measurement.Files,
    kind: Measurement.Kind,
    partial: Measurement.Partial,
    unreadable: Measurement.Unreadable
) derives CanEqual

object Measurement:
  def total(parts: Vector[Measurement]): Measurement =
    val present = parts.filter(_.kind != Kind.Missing)
    Measurement(
      bytes = Bytes.sum(present.map(_.bytes)),
      files = Files.sum(present.map(_.files)),
      kind = if present.isEmpty then Kind.Missing else Kind.Directory,
      partial = if parts.exists(_.partial == Partial.Partial) then Partial.Partial else Partial.Whole,
      unreadable = Unreadable.sum(parts.map(_.unreadable))
    )

  enum Kind derives CanEqual:
    case Missing, File, Directory, Other

  enum Partial derives CanEqual:
    case Whole, Partial

  final case class Limits(entries: Entries, millis: Millis) derives CanEqual

  type Entries = Entries.T
  object Entries extends Newtype[Long, Pure]:
    private[storage] def rawOf(limit: Entries): Long = unwrap(limit)

  type Millis = Millis.T
  object Millis extends Newtype[Long, Pure]:
    private[storage] def rawOf(limit: Millis): Long = unwrap(limit)

  type Bytes = Bytes.T
  object Bytes extends Newtype[Long, Pure]:
    private[storage] def of(count: Long): Bytes = carry(count)
    private[inspection] def sum(parts: Vector[Bytes]): Bytes = carry(parts.map(unwrap).sum)

  type Files = Files.T
  object Files extends Newtype[Long, Pure]:
    private[storage] def of(count: Long): Files = carry(count)
    private[inspection] def sum(parts: Vector[Files]): Files = carry(parts.map(unwrap).sum)

  type Unreadable = Unreadable.T
  object Unreadable extends Newtype[Long, Pure]:
    private[storage] def of(count: Long): Unreadable = carry(count)
    private[inspection] def sum(parts: Vector[Unreadable]): Unreadable = carry(parts.map(unwrap).sum)

  final case class Volume(id: Volume.Id, total: Bytes, usable: Bytes) derives CanEqual

  object Volume:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[storage] def of(text: String): Id = carry(text)
