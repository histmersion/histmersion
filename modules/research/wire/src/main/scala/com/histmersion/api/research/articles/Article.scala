package com.histmersion
package api.research.articles

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

object Article:
  type Title = Title.T
  object Title extends Newtype[String, Pure]
