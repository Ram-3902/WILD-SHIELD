"""Wild Shield — Local Auth & Contacts Server (port 3000)."""

from __future__ import annotations

import json
import secrets
from pathlib import Path
from threading import Lock
from typing import Any

import uvicorn
from fastapi import FastAPI, Header, HTTPException
from fastapi.responses import JSONResponse
from pydantic import BaseModel

DATA_FILE = Path(__file__).parent / "auth_data.json"
_lock = Lock()

app = FastAPI(title="Wild Shield Auth Server")


class AuthPayload(BaseModel):
    username: str
    password: str


class RefreshPayload(BaseModel):
    refreshToken: str


class AddContactPayload(BaseModel):
    password: str
    contactUsername: str
    contactPassword: str


class GetContactsPayload(BaseModel):
    password: str


class DeleteContactPayload(BaseModel):
    password: str
    contactPassword: str


def _load_db() -> dict[str, Any]:
    if not DATA_FILE.exists():
        return {"users": {}, "access_tokens": {}, "refresh_tokens": {}}
    try:
        return json.loads(DATA_FILE.read_text(encoding="utf-8"))
    except Exception:
        return {"users": {}, "access_tokens": {}, "refresh_tokens": {}}


def _save_db(db: dict[str, Any]) -> None:
    DATA_FILE.write_text(json.dumps(db, indent=2), encoding="utf-8")


def _require_access_user(authorization: str | None, db: dict[str, Any]) -> str:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status_code=401, detail="Missing access token")
    token = authorization.removeprefix("Bearer ").strip()
    phone = db["access_tokens"].get(token)
    if not phone or phone not in db["users"]:
        raise HTTPException(status_code=401, detail="Invalid or expired token")
    return phone


@app.exception_handler(HTTPException)
async def http_exception_handler(_, exc: HTTPException) -> JSONResponse:
    return JSONResponse(status_code=exc.status_code, content={"message": exc.detail})


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "OK"}


@app.post("/signup", status_code=201)
def signup(payload: AuthPayload) -> dict[str, str]:
    username = payload.username.strip()
    password = payload.password.strip()
    if not username or not password:
        raise HTTPException(status_code=400, detail="Username and phone number are required")

    with _lock:
        db = _load_db()
        if password in db["users"]:
            raise HTTPException(status_code=409, detail="Phone number already registered")
        db["users"][password] = {
            "username": username,
            "phone_number": password,
            "listOfContacts": [],
        }
        _save_db(db)

    return {"message": "Profile created successfully"}


@app.post("/login")
def login(payload: AuthPayload) -> dict[str, Any]:
    username = payload.username.strip()
    password = payload.password.strip()

    with _lock:
        db = _load_db()
        user = db["users"].get(password)
        if not user or user.get("username") != username:
            raise HTTPException(status_code=401, detail="Invalid username or phone number")

        access_token = secrets.token_urlsafe(32)
        refresh_token = secrets.token_urlsafe(32)
        db["access_tokens"][access_token] = password
        db["refresh_tokens"][refresh_token] = password
        _save_db(db)

    return {
        "accessToken": access_token,
        "refreshToken": refresh_token,
        "user": user,
    }


@app.post("/refresh")
def refresh(payload: RefreshPayload) -> dict[str, str]:
    with _lock:
        db = _load_db()
        phone = db["refresh_tokens"].pop(payload.refreshToken, None)
        if not phone or phone not in db["users"]:
            raise HTTPException(status_code=401, detail="Invalid refresh token")

        access_token = secrets.token_urlsafe(32)
        refresh_token = secrets.token_urlsafe(32)
        db["access_tokens"][access_token] = phone
        db["refresh_tokens"][refresh_token] = phone
        _save_db(db)

    return {"accessToken": access_token, "refreshToken": refresh_token}


@app.post("/add-contact")
def add_contact(
    payload: AddContactPayload,
    authorization: str | None = Header(default=None),
) -> dict[str, Any]:
    with _lock:
        db = _load_db()
        phone = _require_access_user(authorization, db)
        user = db["users"][phone]
        contacts: list[dict[str, str]] = user.setdefault("listOfContacts", [])
        if any(c["password"] == payload.contactPassword for c in contacts):
            raise HTTPException(status_code=409, detail="Contact already exists")
        contacts.append(
            {
                "username": payload.contactUsername.strip(),
                "password": payload.contactPassword.strip(),
            }
        )
        _save_db(db)

    return {"message": "Contact added", "listOfContacts": contacts}


@app.post("/get-contacts")
def get_contacts(
    payload: GetContactsPayload,
    authorization: str | None = Header(default=None),
) -> dict[str, Any]:
    with _lock:
        db = _load_db()
        phone = _require_access_user(authorization, db)
        contacts = db["users"][phone].get("listOfContacts", [])

    return {"message": "Contacts fetched", "listOfContacts": contacts}


@app.post("/delete-contact")
def delete_contact(
    payload: DeleteContactPayload,
    authorization: str | None = Header(default=None),
) -> dict[str, Any]:
    with _lock:
        db = _load_db()
        phone = _require_access_user(authorization, db)
        user = db["users"][phone]
        contacts = [
            c
            for c in user.get("listOfContacts", [])
            if c.get("password") != payload.contactPassword
        ]
        user["listOfContacts"] = contacts
        _save_db(db)

    return {"message": "Contact deleted", "listOfContacts": contacts}


if __name__ == "__main__":
    uvicorn.run(app, host="0.0.0.0", port=3000)
