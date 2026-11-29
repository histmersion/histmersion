package com.histmersion
package server

import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Server)
enum ServerMode:
  case Serve

  case SelfCheck

  case Help
