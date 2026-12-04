package spike.web

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import com.raquo.laminar.api.L.*
import hearth.kindlings.jsoniterderivation.{JsoniterConfig, KindlingsJsonValueCodec}
import org.scalajs.dom

given JsoniterConfig = JsoniterConfig.default.withEnumAsStrings

enum Status derives CanEqual, KindlingsJsonValueCodec:
  case Current, Contested

final case class SourceView(citekey: String, title: String, status: Status) derives CanEqual, KindlingsJsonValueCodec

object Page:
  def card(initial: SourceView): HtmlElement =
    val view = Var(initial)
    div(
      cls("source-card"),
      cls("is-contested") <-- view.signal.map(_.status == Status.Contested),
      h2(child.text <-- view.signal.map(_.title)),
      button(
        cls("btn"),
        "Contest",
        onClick --> (_ => view.update(current => SourceView(current.citekey, current.title, Status.Contested)))
      ),
      pre(child.text <-- view.signal.map(v => writeToString(v)))
    )

  def parse(json: String): SourceView = readFromString[SourceView](json)

@main def startWeb(): Unit =
  val root = dom.document.getElementById("app")
  if root != null then
    val _ = render(root, Page.card(Page.parse("""{"citekey":"a","title":"A","status":"Current"}""")))
