package com.histmersion
package util.data.mirror

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Prefix, "pending G9 (namespaces, not prefixes)")
enum MirrorPlacement:
  case InDirectory(name: MirrorPlacement.Directory)

  case ByType

  case Named(name: MirrorPlacement.Directory)

  def directory: Option[MirrorPlacement.Directory] = this match
    case InDirectory(d) => Some(d)
    case Named(d)       => Some(d)
    case ByType         => None

object MirrorPlacement:
  type Directory = Directory.T
  object Directory extends Newtype[String, Pure]
  type NoteFile = NoteFile.T
  object NoteFile extends Newtype[String, Pure]
  type RecordId = RecordId.T
  object RecordId extends Newtype[String, Pure]

  val SourcesDirectory: Directory = Directory("sources")
  val MetaDirectory: Directory = Directory("meta")

  val SourceFiles: MirrorPlacement = InDirectory(SourcesDirectory)
  val ArticleFiles: MirrorPlacement = ByType
  val MetaFiles: MirrorPlacement = Named(MetaDirectory)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def noteFile(id: RecordId): NoteFile = NoteFile(s"$id.md")
