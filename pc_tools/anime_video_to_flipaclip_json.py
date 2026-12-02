#!/usr/bin/env python3
"""
PC Companion Converter for FrameOverlayDrawer:
Converts any anime video (MP4/MOV) or image into a 24fps FrameOverlayDrawer JSON file
using OpenCV Canny edge detection + contour simplification (compatible with Anime2Sketch
pre-processed frames).

Usage:
    pip install opencv-python numpy
    python anime_video_to_flipaclip_json.py input_anime.mp4 output_24fps.json --fps 24 --max-frames 72
"""
import argparse
import json
import cv2
import numpy as np


def frame_to_strokes(bgr_img, max_strokes=55, epsilon_ratio=0.008):
    h, w = bgr_img.shape[:2]
    gray = cv2.cvtColor(bgr_img, cv2.COLOR_BGR2GRAY)
    blur = cv2.GaussianBlur(gray, (3, 3), 0)
    edges = cv2.Canny(blur, 60, 150)

    contours, _ = cv2.findContours(edges, cv2.RETR_LIST, cv2.CHAIN_APPROX_NONE)
    contours = sorted(contours, key=lambda c: cv2.arcLength(c, False), reverse=True)[:max_strokes]

    strokes = []
    for cnt in contours:
        if len(cnt) < 8:
            continue
        eps = epsilon_ratio * cv2.arcLength(cnt, False)
        approx = cv2.approxPolyDP(cnt, eps, False)
        if len(approx) < 2:
            continue
        pts = [
            {
                "x": round(float(np.clip(pt[0][0] / w, 0.03, 0.97)), 4),
                "y": round(float(np.clip(pt[0][1] / h, 0.03, 0.97)), 4),
            }
            for pt in approx
        ]
        strokes.append({
            "durationMs": int(np.clip(len(pts) * 14, 110, 420)),
            "colorRole": "OUTLINE",
            "points": pts,
        })
    return strokes


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("input", help="Input anime video (.mp4) or image (.png/.jpg)")
    parser.add_argument("output", help="Output JSON path for FrameOverlayDrawer")
    parser.add_argument("--fps", type=int, default=24)
    parser.add_argument("--max-frames", type=int, default=72)
    args = parser.parse_args()

    frames_out = []
    if args.input.lower().endswith((".png", ".jpg", ".jpeg", ".webp")):
        img = cv2.imread(args.input)
        frames_out.append({
            "sceneIndex": 0,
            "sceneTitle": "Scene 1",
            "backgroundStrokes": [],
            "foregroundStrokes": frame_to_strokes(img),
        })
    else:
        cap = cv2.VideoCapture(args.input)
        src_fps = cap.get(cv2.CAP_PROP_FPS) or 24.0
        step = max(1, int(round(src_fps / args.fps)))
        idx = 0
        while cap.isOpened() and len(frames_out) < args.max_frames:
            ret, frame = cap.read()
            if not ret:
                break
            if idx % step == 0:
                frames_out.append({
                    "sceneIndex": 0,
                    "sceneTitle": f"Clip ({len(frames_out) + 1})",
                    "backgroundStrokes": [],
                    "foregroundStrokes": frame_to_strokes(frame),
                })
            idx += 1
        cap.release()

    project = {
        "name": f"Converted {args.input}",
        "fps": args.fps,
        "frames": frames_out,
    }
    with open(args.output, "w", encoding="utf-8") as f:
        json.dump(project, f)
    print(f"Exported {len(frames_out)} frames to {args.output}")


if __name__ == "__main__":
    main()
