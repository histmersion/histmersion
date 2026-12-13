package com.histmersion
package domain.media.assets

import domain.kernel.database.{ReadTx, WriteTx}
import domain.kernel.problem.Problems

trait SourceFacts:
  def current(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source]
  def admitted(source: Asset.Source)(using ReadTx): Either[Problems, Asset.Source] = current(source)
  def locked(source: Asset.Source)(using WriteTx): Either[Problems, Asset.Source]
  def touch(source: Asset.Source, at: Asset.Time)(using WriteTx): Either[Problems, Unit]
