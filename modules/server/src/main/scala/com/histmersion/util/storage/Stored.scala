package com.histmersion
package util.storage

import com.histmersion.ByteCount

import java.time.Instant

final case class Stored(key: Store.Key, kind: Stored.Kind, size: ByteCount, modified: Instant):
  def isFile: Boolean = kind == Stored.Kind.File
  def isDirectory: Boolean = kind == Stored.Kind.Directory

object Stored:

  enum Kind derives CanEqual:
    case File, Directory
