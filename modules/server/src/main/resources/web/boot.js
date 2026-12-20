import * as maplibregl from "/web/vendor/maplibre-gl/maplibre-gl.js";
window.maplibregl = maplibregl;
const start = () => {
  const app = document.createElement("script");
  app.src = "/web/main.js" + new URL(import.meta.url).search;
  document.body.append(app);
};
const contours = document.createElement("script");
contours.src = "/web/vendor/maplibre-contour/maplibre-contour.js";
contours.addEventListener("load", start);
contours.addEventListener("error", start);
document.body.append(contours);
