package com.histmersion
package config.edit

import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Config)
enum SettingSource:
  case Default, File, Environment
