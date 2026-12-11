package com.histmersion
package config.data

import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.config.NewtypeConfig.given
import hearth.kindlings.sconfigderivation.{ConfigDecodingError, ConfigReader}
import io.github.iltotore.iron.constraint.any.Pure
import org.ekrich.config.Config
import com.histmersion.util.data.credits.Credit as ModelCredit

final case class DataConfig(credits: Vector[DataConfig.Credit]) derives ConfigReader

object DataConfig:
  final case class Credit(
      name: Credit.Name,
      usedFor: Credit.UsedFor,
      licence: Credit.Licence,
      licenceUrl: Option[Credit.Url],
      credit: Credit.Text,
      url: Credit.Url,
      onMap: Credit.OnMap
  ) derives ConfigReader:
    def defined: ModelCredit = ModelCredit(
      name = ModelCredit.Name.lift.carried(name),
      usedFor = ModelCredit.UsedFor.lift.carried(usedFor),
      licence = ModelCredit.Licence.lift.carried(licence),
      licenceUrl = licenceUrl.map(ModelCredit.Url.lift.carried(_)),
      credit = ModelCredit.Text.lift.carried(credit),
      url = ModelCredit.Url.lift.carried(url),
      onMap = ModelCredit.OnMap.lift.carried(onMap)
    )

  object Credit:
    type Name = Name.T
    object Name extends Newtype[String, Pure]

    type UsedFor = UsedFor.T
    object UsedFor extends Newtype[String, Pure]

    type Licence = Licence.T
    object Licence extends Newtype[String, Pure]

    type Text = Text.T
    object Text extends Newtype[String, Pure]

    type Url = Url.T
    object Url extends Newtype[String, Pure]

    type OnMap = OnMap.T
    object OnMap extends Newtype[Boolean, Pure]

  final case class Block(data: DataConfig) derives ConfigReader
  final case class Root(histmersion: Block) derives ConfigReader

  def settings(root: Config): Either[ConfigDecodingError, DataConfig] =
    ConfigReader[Root].from(root.root).map(_.histmersion.data)
