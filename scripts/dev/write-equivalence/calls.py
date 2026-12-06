import json
import urllib.error
import urllib.request


class Calls:
    def __init__(self, base, path):
        self.base = base
        self.out = open(path, "w", encoding="utf-8")

    def call(self, name, method, path, body=None):
        data = None if body is None else json.dumps(body).encode("utf-8")
        request = urllib.request.Request(self.base + path, data=data, method=method)
        if data is not None:
            request.add_header("Content-Type", "application/json")
        try:
            with urllib.request.urlopen(request, timeout=600) as answer:
                status, text = answer.status, answer.read().decode("utf-8")
        except urllib.error.HTTPError as refused:
            status, text = refused.code, refused.read().decode("utf-8")
        record = {"name": name, "method": method, "path": path, "status": status, "body": text}
        self.out.write(json.dumps(record) + "\n")
        self.out.flush()
        return status, text

    def quiet(self, method, path):
        request = urllib.request.Request(self.base + path, method=method)
        try:
            with urllib.request.urlopen(request, timeout=600) as answer:
                return answer.status, answer.read().decode("utf-8")
        except urllib.error.HTTPError as refused:
            return refused.code, refused.read().decode("utf-8")

    def close(self):
        self.out.close()
