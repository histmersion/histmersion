package com.histmersion.api.settings

import com.histmersion.api.kernel.WireConfig.given
import com.histmersion.kernel.Newtype
import com.histmersion.kernel.boundary.json.NewtypeJson.given
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure

final case class Field(
    key: Field.Key,
    section: Field.Section,
    kind: Field.Kind,
    doc: Field.Doc,
    default: Option[Field.Value],
    value: Option[Field.Value],
    effective: Option[Field.Value],
    source: Field.Source,
    envVar: Option[Field.Variable],
    restart: Option[Field.Restart],
    credential: Option[Field.Credential],
    locked: Option[Field.Lock],
    resolved: Option[Field.Value]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Field:
  type Key = Key.T
  object Key extends Newtype[String, Pure]

  type Section = Section.T
  object Section extends Newtype[String, Pure]

  type Doc = Doc.T
  object Doc extends Newtype[String, Pure]

  type Value = Value.T
  object Value extends Newtype[String, Pure]

  type Variable = Variable.T
  object Variable extends Newtype[String, Pure]

  type Restart = Restart.T
  object Restart extends Newtype[String, Pure]

  type Lock = Lock.T
  object Lock extends Newtype[String, Pure]

  enum Kind derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("text") case Text
    @named("number") case Number
    @named("flag") case Flag
    @named("list") case Items
    @named("any") case Any

  enum Source derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
    @named("default") case Default
    @named("file") case File
    @named("environment") case Environment

  type Text = Text.T
  object Text extends Newtype[String, Pure]

  final case class Credential(rule: Credential.Rule, form: Credential.Form, shown: Option[Text])
      derives KindlingsJsonValueCodec,
        KindlingsSchema

  object Credential:
    enum Rule derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("environment") case FromEnvironment
      @named("reference") case Reference

    enum Form derives CanEqual, KindlingsJsonValueCodec, KindlingsSchema:
      @named("unset") case Unset
      @named("env") case Environment
      @named("vault") case Vault
      @named("value") case Literal
      @named("plain") case Plain
