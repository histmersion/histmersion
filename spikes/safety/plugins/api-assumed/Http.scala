package com.histmersion.plugin.api

import scala.caps.SharedCapability

trait Http extends SharedCapability:
  def get(url: Http.Url, headers: Vector[Http.Header]): Either[Plugin.Failure, Http.Answer]

@scala.caps.assumeSafe
object Http:
  type Url = Url.T
  object Url extends Plugin.Value[String]

  final case class Header(name: Header.Name, value: Header.Value)

  object Header:
    type Name = Name.T
    object Name extends Plugin.Value[String]

    enum Value derives CanEqual:
      case Plain(text: Value.Text)

      case Hidden(credential: Credential)

    object Value:
      type Text = Text.T
      object Text extends Plugin.Value[String]

  final case class Answer(status: Answer.Status, headers: Map[Header.Name, Header.Value.Text], body: Answer.Body)

  object Answer:
    type Status = Status.T
    object Status extends Plugin.Value[Int]

    type Body = Body.T
    object Body extends Plugin.Value[IArray[Byte]]
