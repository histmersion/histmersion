package com.histmersion
package util.storage.inspection

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure

final case class Measurement(
    bytes: Measurement.Bytes,
    files: Measurement.Files,
    kind: Measurement.Kind,
    partial: Measurement.Partial,
    unreadable: Measurement.Unreadable
) derives CanEqual

object Measurement:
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

  type Files = Files.T
  object Files extends Newtype[Long, Pure]:
    private[storage] def of(count: Long): Files = carry(count)

  type Unreadable = Unreadable.T
  object Unreadable extends Newtype[Long, Pure]:
    private[storage] def of(count: Long): Unreadable = carry(count)

  final case class Volume(id: Volume.Id, total: Bytes, usable: Bytes) derives CanEqual

  object Volume:
    type Id = Id.T
    object Id extends Newtype[String, Pure]:
      private[storage] def of(text: String): Id = carry(text)
