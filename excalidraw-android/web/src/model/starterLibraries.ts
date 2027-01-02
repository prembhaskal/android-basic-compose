import { restoreLibraryItems } from "@excalidraw/excalidraw";
import type { LibraryItem, LibraryItems } from "@excalidraw/excalidraw/types";

export interface StarterPack {
  id: string;
  name: string;
  description: string;
  items: LibraryItem[];
}

const BASE_PROPS = {
  angle: 0,
  strokeColor: "#1e1e1e",
  backgroundColor: "transparent",
  fillStyle: "solid",
  strokeWidth: 2,
  strokeStyle: "solid",
  roughness: 1,
  opacity: 100,
  groupIds: [] as string[],
  frameId: null,
  roundness: null,
  seed: 1,
  version: 1,
  versionNonce: 1,
  isDeleted: false,
  boundElements: null,
  updated: 1,
  link: null,
  locked: false,
};

function regularPolygonPoints(sides: number, radius: number, startAngleDeg = -90): [number, number][] {
  const raw: [number, number][] = [];
  for (let i = 0; i < sides; i++) {
    const rad = ((startAngleDeg + (360 / sides) * i) * Math.PI) / 180;
    raw.push([Math.round(Math.cos(rad) * radius), Math.round(Math.sin(rad) * radius)]);
  }
  const [x0, y0] = raw[0];
  const rel: [number, number][] = raw.map(([x, y]) => [x - x0, y - y0]);
  rel.push([0, 0]); // close polygon
  return rel;
}

function starPoints(pointsCount: number, outerR: number, innerR: number): [number, number][] {
  const raw: [number, number][] = [];
  for (let i = 0; i < pointsCount * 2; i++) {
    const r = i % 2 === 0 ? outerR : innerR;
    const rad = ((-90 + (180 / pointsCount) * i) * Math.PI) / 180;
    raw.push([Math.round(Math.cos(rad) * r), Math.round(Math.sin(rad) * r)]);
  }
  const [x0, y0] = raw[0];
  const rel: [number, number][] = raw.map(([x, y]) => [x - x0, y - y0]);
  rel.push([0, 0]);
  return rel;
}

function makeClosedLine(
  id: string,
  points: [number, number][],
  extra: Record<string, unknown> = {},
) {
  const xs = points.map((p) => p[0]);
  const ys = points.map((p) => p[1]);
  const width = Math.max(...xs) - Math.min(...xs);
  const height = Math.max(...ys) - Math.min(...ys);
  return {
    ...BASE_PROPS,
    id,
    type: "line",
    x: 0,
    y: 0,
    width,
    height,
    points,
    lastCommittedPoint: null,
    startBinding: null,
    endBinding: null,
    startArrowhead: null,
    endArrowhead: null,
    polygon: true,
    ...extra,
  };
}

function makeItem(id: string, name: string, elements: Record<string, unknown>[]): LibraryItem {
  return {
    id,
    status: "published",
    created: 1700000000000,
    name,
    elements: elements as unknown as LibraryItem["elements"],
  };
}

function buildPolygonsPack(): StarterPack {
  const triangle = makeItem("starter-triangle", "Triangle", [
    makeClosedLine("el-tri", regularPolygonPoints(3, 60)),
  ]);
  const rightTriangle = makeItem("starter-right-triangle", "Right Triangle", [
    makeClosedLine("el-rtri", [
      [0, 0],
      [0, 100],
      [110, 100],
      [0, 0],
    ]),
  ]);
  const pentagon = makeItem("starter-pentagon", "Pentagon", [
    makeClosedLine("el-pent", regularPolygonPoints(5, 60)),
  ]);
  const hexagon = makeItem("starter-hexagon", "Hexagon", [
    makeClosedLine("el-hex", regularPolygonPoints(6, 60, 0)),
  ]);
  const octagon = makeItem("starter-octagon", "Octagon", [
    makeClosedLine("el-oct", regularPolygonPoints(8, 60, 22.5)),
  ]);
  const star = makeItem("starter-star", "Star", [
    makeClosedLine("el-star", starPoints(5, 64, 28)),
  ]);
  const parallelogram = makeItem("starter-parallelogram", "Parallelogram", [
    makeClosedLine("el-para", [
      [0, 0],
      [110, 0],
      [85, 70],
      [-25, 70],
      [0, 0],
    ]),
  ]);
  const trapezoid = makeItem("starter-trapezoid", "Trapezoid", [
    makeClosedLine("el-trap", [
      [0, 0],
      [80, 0],
      [105, 70],
      [-25, 70],
      [0, 0],
    ]),
  ]);

  return {
    id: "basic-polygons",
    name: "Basic Polygons",
    description: "Triangle, right triangle, pentagon, hexagon, octagon, star, parallelogram, trapezoid",
    items: [triangle, rightTriangle, pentagon, hexagon, octagon, star, parallelogram, trapezoid],
  };
}

function buildDiagramsPack(): StarterPack {
  const dbGroup = "grp-db";
  const database = makeItem("starter-database", "Database", [
    {
      ...BASE_PROPS,
      id: "el-db-top",
      type: "ellipse",
      x: 0,
      y: 0,
      width: 100,
      height: 30,
      groupIds: [dbGroup],
    },
    makeClosedLine(
      "el-db-left",
      [
        [0, 0],
        [0, 75],
      ],
      { x: 0, y: 15, polygon: false, groupIds: [dbGroup] },
    ),
    makeClosedLine(
      "el-db-right",
      [
        [0, 0],
        [0, 75],
      ],
      { x: 100, y: 15, polygon: false, groupIds: [dbGroup] },
    ),
    {
      ...BASE_PROPS,
      id: "el-db-bottom",
      type: "line",
      x: 0,
      y: 90,
      width: 100,
      height: 16,
      points: [
        [0, 0],
        [50, 16],
        [100, 0],
      ],
      roundness: { type: 2 },
      lastCommittedPoint: null,
      startBinding: null,
      endBinding: null,
      startArrowhead: null,
      endArrowhead: null,
      groupIds: [dbGroup],
    },
  ]);

  const stickyNote = makeItem("starter-sticky", "Sticky Note", [
    {
      ...BASE_PROPS,
      id: "el-sticky",
      type: "rectangle",
      x: 0,
      y: 0,
      width: 120,
      height: 120,
      backgroundColor: "#fff3bf",
      fillStyle: "solid",
      strokeColor: "#e67700",
    },
  ]);

  const callout = makeItem("starter-callout", "Callout", [
    makeClosedLine(
      "el-callout",
      [
        [0, 0],
        [140, 0],
        [140, 80],
        [55, 80],
        [25, 108],
        [30, 80],
        [0, 80],
        [0, 0],
      ],
      { roundness: { type: 2 } },
    ),
  ]);

  const documentShape = makeItem("starter-document", "Document", [
    makeClosedLine("el-doc", [
      [0, 0],
      [85, 0],
      [110, 25],
      [110, 130],
      [0, 130],
      [0, 0],
    ]),
  ]);

  const cloud = makeItem("starter-cloud", "Cloud", [
    makeClosedLine(
      "el-cloud",
      [
        [0, 0],
        [25, -24],
        [65, -26],
        [95, -8],
        [125, 0],
        [135, 28],
        [115, 50],
        [15, 50],
        [-10, 30],
        [0, 0],
      ],
      { roundness: { type: 2 } },
    ),
  ]);

  return {
    id: "diagrams-flowchart",
    name: "Diagrams & Flowchart",
    description: "Database cylinder, cloud, document, sticky note, callout bubble",
    items: [database, cloud, documentShape, stickyNote, callout],
  };
}

export const STARTER_PACKS: StarterPack[] = [buildPolygonsPack(), buildDiagramsPack()];

export const EXCALIDRAW_LIBRARIES_URL = "https://libraries.excalidraw.com";

/** Parse an `.excalidrawlib` JSON string into restored Excalidraw library items. */
export function parseLibraryFile(text: string): LibraryItems {
  let parsed: unknown;
  try {
    parsed = JSON.parse(text);
  } catch {
    throw new Error("Library file is not valid JSON");
  }
  const obj = parsed as { type?: unknown; libraryItems?: unknown; library?: unknown } | null;
  if (!obj || typeof obj !== "object") {
    throw new Error("Not a valid Excalidraw library file");
  }
  const rawItems = obj.libraryItems ?? obj.library;
  if (!Array.isArray(rawItems) || rawItems.length === 0) {
    throw new Error("Library file contains no items");
  }
  return restoreLibraryItems(rawItems as never, "unpublished");
}
