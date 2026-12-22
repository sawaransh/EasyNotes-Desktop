for i in {1..120}; do kill -0 "$1" 2>/dev/null || break; sleep .25; done
kill -0 "$1" 2>/dev/null && exit 1
cd / || exit 1
/bin/mv "$2" "$3/previous.app" || exit 1
if /bin/mv "$3/Lilac Notes.app" "$2"; then
  if /usr/bin/open "$2"; then
    /bin/rm -rf "$3/previous.app" "$3/update.zip"
    /bin/rmdir "$3"
    exit 0
  fi
  /bin/mv "$2" "$3/failed.app"
fi
/bin/mv "$3/previous.app" "$2" && /usr/bin/open "$2"
