package com.histmersion
package util.data

import io.github.iltotore.iron.*

type TableName = TableName.T
object TableName extends Newtype[String, Pure]
