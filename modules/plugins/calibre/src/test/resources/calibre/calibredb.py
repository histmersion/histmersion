import json
import pathlib
import shutil
import sqlite3
import sys
import tempfile


args = sys.argv[1:]
command = args[0]
library = pathlib.Path(args[args.index("--with-library") + 1])
if command == "seed":
    library.mkdir(parents=True, exist_ok=True)
    library = pathlib.Path(tempfile.mkdtemp(prefix="crafted-", dir=library)).resolve()
    db = sqlite3.connect(library / "metadata.db")
    db.executescript(pathlib.Path(__file__).with_name("library.sql").read_text())
    db.commit()
    folder = library / "Ada Writer/Atlas (1)"
    folder.mkdir(parents=True)
    (folder / "Atlas.pdf").write_bytes(b"%PDF-1.5\ncrafted atlas")
    (folder / "Atlas.epub").write_bytes(b"PK crafted epub")
    (folder / "cover.jpg").write_bytes(b"crafted cover")
    print(str(library))
    sys.exit(0)
if command == "link":
    outside = library.parent / (library.name + "-outside")
    outside.mkdir()
    (outside / "Atlas.pdf").write_bytes(b"crafted outside")
    (outside / "cover.jpg").write_bytes(b"crafted outside")
    (library / "Ada Writer/linked").symlink_to(outside, target_is_directory=True)
    sys.exit(0)

with (library / "calls.jsonl").open("a") as log:
    log.write(json.dumps(args) + "\n")
if (library / "busy").exists():
    print("Another calibre program is running. Close the Calibre GUI.")
    sys.exit(1)
if command == "list" and (library / "malformed").exists():
    print("{}")
    sys.exit(0)

db = sqlite3.connect(library / "metadata.db")
db.row_factory = sqlite3.Row


def scalar(sql, book):
    row = db.execute(sql, (book,)).fetchone()
    return row[0] if row else None


def update(book, name, value):
    if name in ("title", "pubdate"):
        db.execute("UPDATE books SET " + name + "=? WHERE id=?", (value, book))
    elif name == "authors":
        db.execute("DELETE FROM books_authors_link WHERE book=?", (book,))
        for author in value.split(" & "):
            key = db.execute("INSERT INTO authors(name) VALUES (?)", (author,)).lastrowid
            db.execute("INSERT INTO books_authors_link VALUES (?, ?)", (book, key))
    elif name in ("publisher", "tags"):
        table, link = ("publishers", "books_publishers_link") if name == "publisher" else ("tags", "books_tags_link")
        db.execute("DELETE FROM " + link + " WHERE book=?", (book,))
        for text in (value.split(",") if name == "tags" else [value]):
            key = db.execute("INSERT INTO " + table + "(name) VALUES (?)", (text,)).lastrowid
            db.execute("INSERT INTO " + link + " VALUES (?, ?)", (book, key))
    elif name == "comments":
        db.execute("DELETE FROM comments WHERE book=?", (book,))
        db.execute("INSERT INTO comments VALUES (?, ?)", (book, value))
    elif name == "identifiers":
        db.execute("DELETE FROM identifiers WHERE book=?", (book,))
        for entry in value.split(","):
            key, text = entry.split(":", 1)
            db.execute("INSERT INTO identifiers VALUES (?, ?, ?)", (book, key, text))


if command == "list":
    query = args[args.index("--search") + 1] if "--search" in args else None
    limit = int(args[args.index("--limit") + 1])
    if query and query.startswith("id:"):
        rows = db.execute("SELECT * FROM books WHERE id=?", (int(query[3:]),)).fetchall()
    elif query:
        rows = db.execute("SELECT * FROM books WHERE title LIKE ? OR author_sort LIKE ? ORDER BY id DESC", ("%" + query + "%", "%" + query + "%")).fetchall()
    else:
        rows = db.execute("SELECT * FROM books ORDER BY id DESC").fetchall()
    result = []
    for row in rows[:limit]:
        book = row["id"]
        item = dict(row)
        item["authors"] = scalar("SELECT group_concat(a.name, ' & ') FROM authors a JOIN books_authors_link l ON l.author=a.id WHERE l.book=?", book) or ""
        item["publisher"] = scalar("SELECT p.name FROM publishers p JOIN books_publishers_link l ON l.publisher=p.id WHERE l.book=?", book)
        item["comments"] = scalar("SELECT text FROM comments WHERE book=?", book)
        item["tags"] = [r[0] for r in db.execute("SELECT t.name FROM tags t JOIN books_tags_link l ON l.tag=t.id WHERE l.book=?", (book,))]
        item["identifiers"] = dict(db.execute("SELECT type, val FROM identifiers WHERE book=?", (book,)))
        item["formats"] = [str(library / row["path"] / (r[0] + "." + r[1].lower())) for r in db.execute("SELECT name, format FROM data WHERE book=?", (book,))]
        item["cover"] = str(library / row["path"] / "cover.jpg") if row["has_cover"] else None
        result.append(item)
    print(json.dumps(result))
elif command == "add":
    source = pathlib.Path(args[1])
    title = args[args.index("--title") + 1]
    book = db.execute("INSERT INTO books(title, author_sort, path, has_cover) VALUES (?, '', '', 0)", (title,)).lastrowid
    relative = "Added/Book (" + str(book) + ")"
    db.execute("UPDATE books SET path=? WHERE id=?", (relative, book))
    folder = library / relative
    folder.mkdir(parents=True)
    shutil.copyfile(source, folder / ("Book" + source.suffix))
    db.execute("INSERT INTO data VALUES (?, 'Book', ?)", (book, source.suffix[1:].upper()))
    update(book, "authors", args[args.index("--authors") + 1])
    if "--tags" in args:
        update(book, "tags", args[args.index("--tags") + 1])
    identifiers = [args[i + 1] for i, value in enumerate(args) if value == "--identifier"]
    if "--isbn" in args:
        identifiers.append("isbn:" + args[args.index("--isbn") + 1])
    if identifiers:
        update(book, "identifiers", ",".join(identifiers))
    print("Added book ids: " + str(book))
elif command == "add_format":
    book, source = int(args[3]), pathlib.Path(args[4])
    folder = library / scalar("SELECT path FROM books WHERE id=?", book)
    folder.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(source, folder / ("Book" + source.suffix))
    db.execute("DELETE FROM data WHERE book=? AND format=?", (book, source.suffix[1:].upper()))
    db.execute("INSERT INTO data VALUES (?, 'Book', ?)", (book, source.suffix[1:].upper()))
elif command == "set_metadata":
    book = int(args[3])
    for index, value in enumerate(args):
        if value == "--field":
            name, text = args[index + 1].split(":", 1)
            update(book, name, text)
else:
    sys.exit(2)
db.commit()
