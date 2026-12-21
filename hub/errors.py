"""The errors the public API answers with: `{"error": code, "detail": ...}` plus any extra fields."""


class ApiError(Exception):
    def __init__(self, status, code, detail=None, **extra):
        super().__init__(f"{code}: {detail}")
        self.status = status
        self.code = code
        self.detail = detail
        self.extra = extra

    def body(self):
        return {"error": self.code, "detail": self.detail, **self.extra}


def bad_request(detail):
    return ApiError(400, "bad_request", detail)


def unsupported(detail=None):
    return ApiError(404, "unsupported", detail)


def unknown_robot(robot_id):
    return ApiError(404, "unknown_robot", robot_id)


def refused(detail, **extra):
    return ApiError(409, "refused", detail, **extra)


def changed(detail, **extra):
    return ApiError(409, "changed", detail, **extra)


def unreachable(detail, **extra):
    return ApiError(502, "unreachable", detail, **extra)


def busy(detail):
    return ApiError(503, "busy", detail)
