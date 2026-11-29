package com.histmersion
package domain.library.ingest

import com.histmersion.util.storage.{Blob, ByteSource, HandedFile}
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.library.collections.CollectionLibrary
import com.histmersion.util.storage.HandedFile

final case class Upload(name: Upload.Name, size: Upload.Size, bytes: ByteSource)

object Upload:
  export CollectionLibrary.Bytes

  @tolerated(LintRule.G46, "pending G46 (re-export, don't alias)")
  type InlineName = Name
  val InlineName: Name.type = Name
  export HandedFile.Snapshot.Name
  export HandedFile.Snapshot.Size

  def handed(file: HandedFile.Snapshot): Upload = Upload(file.name, file.size, file.bytes)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def stored(blob: Blob): Upload = Upload(Name(blob.key.name.value), Size(blob.size.value), blob.asSource)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def inline(name: InlineName, bytes: Bytes): Upload =
    Upload(name, Size(bytes.value.length.toLong), ByteSource.bytes(ByteSource.Content(bytes.value)))
