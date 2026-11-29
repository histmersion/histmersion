package com.histmersion
package domain.personal.seen

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

type SeenBoard = SeenBoard.T

object SeenBoard extends Newtype[String, Pure]
