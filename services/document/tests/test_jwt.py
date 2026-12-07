import base64
import datetime as dt

import pytest

from app.config import Settings, SettingsError
from app.security.jwt import InvalidToken, decode_token
from tests.conftest import ISSUED_BY_GO, SECRET, make_token


def test_accepts_token_issued_by_go_auth_service():
    p = decode_token(ISSUED_BY_GO, SECRET)
    assert p.registration == "CRM12345"
    assert p.role == "physician"
    assert p.name == "Dra. Helena Martins"
    assert p.registration_type == "crm"


def test_accepts_fresh_token():
    assert decode_token(make_token(), SECRET).registration == "COREN54321"


@pytest.mark.parametrize(
    "token",
    [
        pytest.param(make_token(secret="f" * 32), id="assinatura errada"),
        pytest.param(make_token(algorithm="HS512"), id="HS512"),
        pytest.param(make_token(iss="someone-else"), id="issuer errado"),
        pytest.param(make_token(exp=None), id="sem exp"),
        pytest.param(make_token(sub=None), id="sem sub"),
        pytest.param(make_token(sub=""), id="sub vazio"),
        pytest.param(
            make_token(
                iat=dt.datetime.now(dt.UTC) - dt.timedelta(hours=3),
                exp=dt.datetime.now(dt.UTC) - dt.timedelta(hours=2),
            ),
            id="vencido",
        ),
        pytest.param("", id="vazio"),
        pytest.param("abc", id="lixo"),
        pytest.param("a.b.c", id="três partes lixo"),
    ],
)
def test_rejects_invalid_tokens(token):
    with pytest.raises(InvalidToken):
        decode_token(token, SECRET)


def test_rejects_alg_none_keeping_original_signature():
    valid = make_token()
    header = base64.urlsafe_b64encode(b'{"alg":"none","typ":"JWT"}').rstrip(b"=").decode()
    tampered = header + valid[valid.index(".") :]
    with pytest.raises(InvalidToken):
        decode_token(tampered, SECRET)


def test_settings_refuse_short_secret():
    with pytest.raises(SettingsError, match="JWT_SECRET"):
        Settings.from_env({"JWT_SECRET": "curto"})


def test_settings_from_env():
    s = Settings.from_env({"JWT_SECRET": SECRET, "DATABASE_URL": "postgresql://x"})
    assert s.jwt_secret == SECRET and s.database_url == "postgresql://x"
