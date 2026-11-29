package com.histmersion
package util.data

import io.github.iltotore.iron.*

type DataOwner = DataOwner.T
object DataOwner extends Newtype[String, Pure]
