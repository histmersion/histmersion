package com.histmersion
package pluginhost

import io.github.iltotore.iron.constraint.string.Match

type RegistryName = RegistryName.T
object RegistryName extends Newtype[String, Match["[a-z0-9][a-z0-9-]*"]]
