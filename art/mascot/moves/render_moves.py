"""Render the mascot's extra moves for the app: nod, head shake, shrug, bow, spin and dance.

The moves are written like the clips in the mascot's build script (`Mascot XI - build script.py`,
`CLIPS`), with its own helpers, and rendered through its `Device` camera and export setup, so
they line up with every other animation in `art/mascot/` and can follow one another without the
mascot jumping. The build script stays as it is: this file only adds clips beside it.

Run it in Blender on a COPY of `Mascot XI.blend` (it writes keys far past the clips' timeline):

    Blender -b copy.blend --python render_moves.py -- <out folder> [name ...]

It writes `<out>/<name>/f_000.png ...`, one frame every 80 ms, transparent, 368 x 448.
`encode_moves.sh` turns each folder into `mascot_anim_<name>.webp`. Limits: the camera was
framed for the original clips, so a new move must stay inside their space (the cheer's jump and
spread arms); `render_moves.py` doesn't check that, but `encode_moves.sh` warns when a frame
touches the picture's edge.
"""
import math
import os
import sys

import bpy

exec(open(os.path.expanduser("~/Desktop/mascot/Mascot XI - build script.py")).read(), globals())

FRAME_S = 0.08          # 80 ms a frame, as the other animations


def clip_nod(t):
    """Nod twice, eyes smiling: "yes" or "got it" (1.3 s)."""
    p = _pose()
    k = _window(t, 0.0, 0.12, 1.05, 1.3)
    nod = 0.5 - 0.5 * math.cos(2 * math.pi * 1.7 * t)        # down and back up, twice
    _add(p, 'Helmet', (13.0 * nod * k, 0.0, 0.0))
    _add(p, 'Chest shell', (2.5 * nod * k, 0.0, 0.0))
    _face(p, 'happy', 0.8 * _window(t, 0.05, 0.25, 1.0, 1.25))
    return p


def clip_shake(t):
    """Shake the head, brows sad: "no" or "I don't have that" (1.5 s)."""
    p = _pose()
    k = _window(t, 0.0, 0.15, 1.15, 1.5)
    turn = math.sin(2 * math.pi * 2.1 * t)
    _add(p, 'Helmet', (2.0 * k, 0.0, 15.0 * turn * k))
    _add(p, 'Chest shell', (0.0, 0.0, 3.0 * turn * k))
    _brows(p, 'Sad', 0.6 * k)
    _mouth(p, 'Flat', 0.8 * k)
    _gaze(p, -0.25 * turn * k, -0.1 * k)
    return p


def clip_shrug(t):
    """Shrug: shoulders up, forearms out, head to one side: "I didn't catch that" (1.8 s)."""
    p = _pose()
    k = _window(t, 0.0, 0.3, 1.25, 1.8)
    p['loc'][2] = 0.035 * k                                   # the shoulders lift it a little
    _squash(p, -0.02 * k)
    _both(p, 'Upper arm', (-8.0 * k, -16.0 * k, 0.0))
    _both(p, 'Forearm', (-48.0 * k, -28.0 * k, 0.0))
    _add(p, 'Helmet', (-3.0 * k, 9.0 * k, 4.0 * k))
    _add(p, 'Chest shell', (0.0, -2.0 * k, 0.0))
    _brows(p, 'Up', 0.9 * k)
    _eyes(p, 'Wide', 0.3 * k)
    _mouth(p, 'Wavy', 0.7 * k)
    _blink(p, t, 1.45)
    return p


def clip_bow(t):
    """A small bow with closed, smiling eyes: "thank you" (2.0 s)."""
    p = _pose()
    k = _window(t, 0.0, 0.55, 1.15, 1.85)
    _add(p, 'Chest shell', (20.0 * k, 0.0, 0.0))
    _add(p, 'Helmet', (12.0 * k, 0.0, 0.0))
    _both(p, 'Upper arm', (10.0 * k, 4.0 * k, 0.0))
    _both(p, 'Forearm', (-20.0 * k, 0.0, 0.0))
    _squash(p, 0.03 * k)
    _face(p, 'happy', _window(t, 0.2, 0.5, 1.3, 1.7))
    return p


def clip_spin(t):
    """A hop and one full turn, arms out a little, then a happy landing (1.7 s)."""
    p = _pose()
    crouch = _window(t, 0.0, 0.15, 0.2, 0.3)
    turn = smooth(0.25, 1.15, t)
    air = math.sin(math.pi * (t - 0.25) / 0.9) if 0.25 < t < 1.15 else 0.0
    land = _window(t, 1.1, 1.18, 1.25, 1.5)
    arms = _window(t, 0.15, 0.4, 1.0, 1.35)
    p['turn'][2] = 360.0 * turn
    p['loc'][2] = 0.18 * air
    _squash(p, 0.07 * crouch + 0.05 * land - 0.03 * air)
    _both(p, 'Upper arm', (0.0, -26.0 * arms, 0.0))
    _both(p, 'Forearm', (8.0 * arms, -12.0 * arms, 0.0))
    _face(p, 'laugh', _window(t, 0.2, 0.4, 1.3, 1.6))
    return p


def clip_dance(t):
    """A short groove: bounce on the beat, hips swaying, arms pumping in turn, head bobbing (3.2 s)."""
    p = _pose()
    env = _window(t, 0.0, 0.3, 2.85, 3.2)
    beat = 2.2                                                # beats a second
    half = math.sin(math.pi * beat * t)                      # -1 .. 1, one side per beat
    bounce = abs(math.sin(math.pi * beat * t))
    p['loc'][2] = 0.06 * bounce * env
    _squash(p, 0.05 * (1.0 - bounce) * env - 0.02 * bounce * env)
    p['turn'][1] = 5.0 * half * env
    p['turn'][2] = 14.0 * half * env
    up_r, up_l = 0.5 + 0.5 * half, 0.5 - 0.5 * half
    _add(p, 'Upper arm R', (-10.0 * env, (12.0 + 34.0 * up_r) * env, 0.0))
    _add(p, 'Upper arm L', (-10.0 * env, -(12.0 + 34.0 * up_l) * env, 0.0))
    _add(p, 'Forearm R', ((-30.0 - 25.0 * up_r) * env, 10.0 * env, 0.0))
    _add(p, 'Forearm L', ((-30.0 - 25.0 * up_l) * env, -10.0 * env, 0.0))
    _add(p, 'Helmet', (5.0 * math.sin(2 * math.pi * beat * t) * env, -5.0 * half * env, -6.0 * half * env))
    _add(p, 'Chest shell', (0.0, 3.0 * half * env, 0.0))
    _both(p, 'Thigh', (-6.0 * bounce * env, 0.0, 0.0))
    _face(p, 'happy', _window(t, 0.15, 0.4, 2.7, 3.05))
    _gaze(p, 0.3 * half * env, 0.0)
    return p


MOVES = {
    'nod': (clip_nod, 1.3),
    'shake': (clip_shake, 1.5),
    'shrug': (clip_shrug, 1.8),
    'bow': (clip_bow, 2.0),
    'spin': (clip_spin, 1.7),
    'dance': (clip_dance, 3.2),
}


def render(out, names):
    """Render each named move as PNG frames, one every FRAME_S seconds, ending at rest.

    Args:
        out: The folder to write into, e.g. "/tmp/moves"; each move gets a folder of its own.
        names: Which moves, e.g. ["nod", "bow"]; all of MOVES when empty.
    """
    base = 40000        # far past the baked clips, so their keys don't move these poses
    with _export_setup('Device', DEVICE_SIZE, 48) as scene:
        for n, name in enumerate(names or MOVES):
            fn, seconds = MOVES[name]
            where = os.path.join(out, name)
            os.makedirs(where, exist_ok=True)
            count = int(round(seconds / FRAME_S)) + 1
            for i in range(count):
                f = base + n * 1000 + i
                _apply_pose(fn(min(i * FRAME_S, seconds)), frame=f)
                scene.frame_set(f)
                scene.render.filepath = os.path.join(where, 'f_%03d.png' % i)
                bpy.ops.render.render(write_still=True)
            print('rendered', name, count, 'frames')


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--') + 1:]
    render(args[0], args[1:])
