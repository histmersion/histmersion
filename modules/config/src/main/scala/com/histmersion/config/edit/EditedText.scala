package com.histmersion
package config.edit

import scala.annotation.tailrec
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.UtilSettings)
final case class EditedText(text: ConfigFileState.Text, changed: List[SettingKey], unchanged: List[SettingKey])
