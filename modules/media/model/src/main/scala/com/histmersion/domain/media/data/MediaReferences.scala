package com.histmersion
package domain.media.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.media.assets.Asset
import domain.media.links.AssetLink
import util.identity.Record

trait MediaReferences:
  def source(key: Asset.Source): Either[Problems, Option[Id[Record]]]
  def target(target: AssetLink.Target): Either[Problems, Option[Id[Record]]]
