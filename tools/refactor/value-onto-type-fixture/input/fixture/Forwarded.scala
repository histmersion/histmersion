package com.histmersion
package fixture

import io.github.iltotore.iron.constraint.any.Pure

object Canon:
  type Name = Name.T
  object Name extends Newtype[String, Pure]

object Alias:
  export Canon.Name as Label

object Unlisted:
  export Canon.Name as Tag

object Forwarded:
  def again(n: Canon.Name): Alias.Label = Alias.Label(n.value)
  def assumed(n: Alias.Label): Canon.Name = Canon.Name.assume(n.value)
  def unlisted(n: Canon.Name): Unlisted.Tag = Unlisted.Tag(n.value)
  def unlistedAssumed(n: Canon.Name): Unlisted.Tag = Unlisted.Tag.assume(n.value)
