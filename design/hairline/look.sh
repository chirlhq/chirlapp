#!/bin/sh
# Rebuilds every figure and its check sheets. Needs the hairline-create skill.
cd "$(dirname "$0")" || exit 1
look="${HAIRLINE:-$HOME/.claude/skills/hairline-create}/look.mjs"
one() { [ -z "$only" ] || [ "$only" = "$1" ] || return 0; echo "== $1"; node "$look" "$1.js" --answer="$2" --edge="$3" --edge="$4" 2>&1 | grep -E '^(9|8|12|4|3) |rror|fix|built|answer '; }
only="$1"
one cradle 31,-9,33 -50,40,0 50,-34,0
one trays 44,46,39 0,62,10 88,0,64
one cardfile 41,30,46 0,86,0 82,-5,50
one bell 0,0,66 -40,40,0 0,0,70
one bin -24,-24,100 20,20,0 -24,-24,120
one unplugged 30,0,14 80,0,0 -60,0,20
one pegs 17,51,12 0,102,0 102,0,0
one gate -51,27,56 -73,27,96 73,-27,0
one safe 11,40,42 28,-76,84 -49,18,0
one purse 12,17,79 88,-13,18 -40,15,69
one reel 31,-21,14 -60,77,14 96,22,14
one post 30,-6,59 -70,58,0 79,-23,59
one wheels 10.8,-3.9,62 -60,20,31 60,-20,31
