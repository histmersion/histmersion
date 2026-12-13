val state = SubjectState(items = items, autopilot = SubjectState.empty.autopilot, ingested = Vector.empty)
val other = Thing(items = items)
class Delegating:
  export delegate.{counts, create, detail, pending}
  export other.{counts, create, detail}
