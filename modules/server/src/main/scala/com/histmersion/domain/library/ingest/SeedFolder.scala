package com.histmersion
package domain.library.ingest

import com.histmersion.domain.media.assets.NewFigure
import com.histmersion.domain.library.Citekey
import io.github.iltotore.iron.constraint.any.Pure

trait SeedFolder:
  def notes: List[SeedFolder.Note]

  def read(name: SeedFolder.Name): Option[SeedNote]

  def figures(name: SeedFolder.Name, citekey: Citekey, maxBytes: SeedFolder.MaxBytes): List[NewFigure]

object SeedFolder:
  type MaxBytes = MaxBytes.T
  object MaxBytes extends Newtype[Long, Pure]
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Note = Note.T
  object Note extends Newtype[String, Pure]
