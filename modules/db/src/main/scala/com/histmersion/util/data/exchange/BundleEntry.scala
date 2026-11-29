package com.histmersion
package util.data.exchange

import io.github.iltotore.iron.*

type BundleEntry = BundleEntry.T
object BundleEntry extends Newtype[String, Pure]
