package com.histmersion
package config

import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
final case class HotNode(name: HotNode.Name, deps: List[HotNode.Deps], keys: List[HotNode.Keys])

object HotNode:
  type Name = Name.T
  object Name extends Newtype[String, Pure]
  type Deps = Deps.T
  object Deps extends Newtype[String, Pure]
  type Keys = Keys.T
  object Keys extends Newtype[String, Pure]
