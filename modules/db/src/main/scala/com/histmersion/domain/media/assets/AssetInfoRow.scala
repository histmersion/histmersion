package com.histmersion
package domain.media.assets

import com.augustnagro.magnum.DbCodec
import com.histmersion.util.database.NewtypeColumns.given
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{tolerated, LintRule}

final private[assets] case class AssetInfoRow(
    name: AssetInfoRow.Name,
    mime: AssetInfoRow.Mime,
    bytes: AssetInfoRow.Bytes,
    sha256: Sha256,
    width: Option[AssetInfoRow.Width],
    height: Option[AssetInfoRow.Height]
) derives DbCodec

@tolerated(LintRule.Visibility, "pending G11 (what only its (sub)domain names is package-private)")
object AssetInfoRow:
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Mime = Mime.T
  object Mime extends Newtype[String, Pure]
  type Bytes = Bytes.T
  object Bytes extends Newtype[Int, Pure]
  type Width = Width.T
  object Width extends Newtype[Int, Pure]
  type Height = Height.T
  object Height extends Newtype[Int, Pure]
