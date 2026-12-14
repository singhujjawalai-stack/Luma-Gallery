# Luma Gallery — changelog

## 1.1 (build 2)

**Widget**
- The person widget now opens that person's photos when you tap it. Before, it
  only opened the app.
- Pick who the widget shows: Settings → Names & faces → Widget person.
- The photo widget skips photos in locked folders and hidden items.

**People**
- Undo after merging two people. The bar stays up for 8 seconds.
- The face scan looks again at photos that were edited or replaced, and still
  skips photos that did not change.

**Gallery**
- Photo cleanup: soft-focus photos (scored on the phone), large files and
  screenshots.
- Back up and restore now also carries favorites, custom albums, album locks,
  hidden items and hidden or locked folders.
- Search: filter by folder, plus recent searches.
- On Android 14+ with "selected photos" access, a banner offers to allow all
  photos instead of looking empty.
- Double-tap zoom keeps the spot you tapped under your finger.

**Privacy**
- Lock the app with your phone lock. It asks again each time the app returns.

**Stability**
- A crash log is saved on the phone and can be shared from Settings.
- Unit tests for the face maths (7 checks).
- Database version 11, with a migration that keeps existing data.

## 1.0 (build 1)

- First release: gallery, albums, People, search, editor, Trash, widgets,
  locks, memories, duplicates.
