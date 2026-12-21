"""Standalone FastAPI entry point for VortiCast ML Service."""

import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.api.endpoints import environmental_features, health, predictions, satellite
from app.core.config import settings

logger = logging.getLogger("vorticast.ml")


@asynccontextmanager
async def lifespan(app: FastAPI):
    loader = health.get_model_loader()
    track_ver, intensity_ver = loader.get_loaded_versions()
    logger.info(
        "Starting %s (configured_model_version=%s, track_loaded=%s, intensity_loaded=%s)",
        settings.SERVICE_NAME,
        loader.model_version,
        track_ver,
        intensity_ver,
    )
    yield


def create_app() -> FastAPI:
    app = FastAPI(
        title=settings.SERVICE_NAME,
        version=settings.VERSION,
        description="Stateless Python ML inference microservice for VortiCast.",
        docs_url="/docs",
        redoc_url="/redoc",
        lifespan=lifespan,
    )

    app.include_router(health.router, prefix=settings.API_PREFIX)
    app.include_router(predictions.router, prefix=settings.API_PREFIX)
    app.include_router(environmental_features.router, prefix=settings.API_PREFIX)
    app.include_router(satellite.router, prefix=settings.API_PREFIX)

    return app


app = create_app()
