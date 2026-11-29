package com.histmersion
package domain

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type ItemKey = ItemKey.T

object ItemKey extends Newtype[String, Pure]
