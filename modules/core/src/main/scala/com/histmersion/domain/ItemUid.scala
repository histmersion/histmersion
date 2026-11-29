package com.histmersion
package domain

import io.github.iltotore.iron.*
import io.github.iltotore.iron.constraint.any.Pure

import java.util.UUID

type ItemUid = ItemUid.T

object ItemUid extends Newtype[UUID, Pure]
