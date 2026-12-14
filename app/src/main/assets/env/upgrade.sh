#!/system/bin/sh
# usage:
#   sh upgrade.sh setup  <viewDir> <pkgDataPath>
#   sh upgrade.sh remove <viewDir> <pkgDataPath>
#
# setup prints exactly one line:
#   ALREADY_SYMLINK SYMLINK_CREATED SYMLINK_OTHER TERMUX_INSTALLED NO_ROOT SYMLINK_FAILED BAD_ARGS
# remove prints exactly one line:
#   LINK_REMOVED LINK_OTHER TERMUX_INSTALLED NO_ROOT BAD_ARGS
#
# A symlink at /data/data/com.termux is replaced when its target points inside our
# own package data dir (covers the legacy layout that linked the real tree).
VIEWDIR="$2"
PKGDATA="$3"
LINK="/data/data/com.termux"
SU="/system/bin/su"

if [ -z "$VIEWDIR" ] || [ -z "$PKGDATA" ]; then
    echo "BAD_ARGS"
    exit 2
fi

norm() {
    printf '%s' "$1" | sed 's|^/data/user/[0-9]*/|/data/data/|'
}
VIEWDIR_NORM="$(norm "$VIEWDIR")"
PKGDATA_NORM="$(norm "$PKGDATA")"

# Never stat su: SELinux may hide it from this uid while direct exec still works.
HAS_ROOT=0
if "$SU" -c id 2>/dev/null | grep -q "uid=0"; then
    HAS_ROOT=1
fi

is_ours() {
    # $1 = symlink target; ours if it points inside our package data dir.
    T="$(norm "$1")"
    case "$T" in
        "$PKGDATA_NORM"/*) return 0 ;;
    esac
    return 1
}

if [ "$1" = "remove" ]; then
    if [ -L "$LINK" ]; then
        TARGET="$(readlink "$LINK" 2>/dev/null)"
        if is_ours "$TARGET"; then
            if [ "$HAS_ROOT" -eq 1 ]; then
                "$SU" -c "rm -f '$LINK'" 2>/dev/null
                [ ! -e "$LINK" ] && [ ! -L "$LINK" ] && { echo "LINK_REMOVED"; exit 0; }
                echo "SYMLINK_FAILED"
                exit 1
            fi
            echo "NO_ROOT"
            exit 1
        fi
        echo "LINK_OTHER"
        exit 1
    fi
    if [ -d "$LINK" ]; then
        echo "TERMUX_INSTALLED"
        exit 1
    fi
    echo "LINK_REMOVED"
    exit 0
fi

# default: setup
if [ -L "$LINK" ]; then
    TARGET="$(readlink "$LINK" 2>/dev/null)"
    if [ "$(norm "$TARGET")" = "$VIEWDIR_NORM" ]; then
        echo "ALREADY_SYMLINK"
        exit 0
    fi
    if ! is_ours "$TARGET"; then
        echo "SYMLINK_OTHER"
        exit 1
    fi
    # Legacy target of our own: replace it with the view dir.
    if [ "$HAS_ROOT" -eq 1 ]; then
        "$SU" -c "ln -sfn '$VIEWDIR' '$LINK'" 2>/dev/null
        if [ "$(norm "$(readlink "$LINK" 2>/dev/null)")" = "$VIEWDIR_NORM" ]; then
            echo "SYMLINK_CREATED"
            exit 0
        fi
    fi
    echo "SYMLINK_FAILED"
    exit 1
fi

if [ -d "$LINK" ]; then
    echo "TERMUX_INSTALLED"
    exit 1
fi

if [ "$HAS_ROOT" -eq 1 ]; then
    "$SU" -c "ln -sfn '$VIEWDIR' '$LINK'" 2>/dev/null
    if [ -L "$LINK" ]; then
        echo "SYMLINK_CREATED"
        exit 0
    fi
    echo "SYMLINK_FAILED"
    exit 1
fi

echo "NO_ROOT"
exit 1
