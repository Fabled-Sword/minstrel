package apierror

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
)

type Error struct {
	Status  int
	Code    string
	Message string
	Cause   error
}

func (e *Error) Error() string {
	if e.Cause != nil {
		return fmt.Sprintf("%s: %v", e.Message, e.Cause)
	}
	return e.Message
}

func (e *Error) Unwrap() error { return e.Cause }

// From returns err as *Error if it (or anything in its chain) is one;
// otherwise wraps err in an Internal.
func From(err error) *Error {
	if err == nil {
		return nil
	}
	var apiErr *Error
	if errors.As(err, &apiErr) {
		return apiErr
	}
	return Internal(err)
}

func NotFound(what string) *Error {
	return &Error{Status: 404, Code: what + "_not_found", Message: what + " not found"}
}

func BadRequest(code, message string) *Error {
	return &Error{Status: 400, Code: code, Message: message}
}

func Conflict(code, message string) *Error {
	return &Error{Status: 409, Code: code, Message: message}
}

func Forbidden(code, message string) *Error {
	return &Error{Status: 403, Code: code, Message: message}
}

func Unauthorized(code, message string) *Error {
	return &Error{Status: 401, Code: code, Message: message}
}

func TooManyRequests(code, message string) *Error {
	return &Error{Status: 429, Code: code, Message: message}
}

func Internal(cause error) *Error {
	return &Error{Status: 500, Code: "server_error", Message: "internal server error", Cause: cause}
}

// InternalMsg returns a 500 Error with a custom user-facing message
// and a cause for logging. Use when the call site has a meaningful
// message that should appear on the wire (e.g. "lookup failed") rather
// than the generic "internal server error" from Internal.
func InternalMsg(message string, cause error) *Error {
	return &Error{Status: 500, Code: "server_error", Message: message, Cause: cause}
}

var (
	ErrNotFound     = &Error{Status: 404, Code: "not_found", Message: "not found"}
	ErrForbidden    = &Error{Status: 403, Code: "forbidden", Message: "forbidden"}
	ErrUnauthorized = &Error{Status: 401, Code: "unauthorized", Message: "authentication required"}
)

// New returns an Error with any status, code and message, for the cases the
// named constructors don't cover (a 404 with its own code, say).
func New(status int, code, message string) *Error {
	return &Error{Status: status, Code: code, Message: message}
}

// Body is the one error envelope every native /api response uses:
//
//	{"error": {"code": "...", "message": "..."}}
//
// The code is stable and is what clients map to their own copy; the message
// is English for logs and for codes a client doesn't know. Subsonic's /rest
// keeps its own envelope, which its apps expect.
type Body struct {
	Error Payload `json:"error"`
}

// Payload is the inside of Body.
type Payload struct {
	Code    string `json:"code"`
	Message string `json:"message"`
}

// Write answers err in the Body envelope. If err is or wraps an *Error, its
// Status, Code and Message are used; anything else is a 500 server_error, so
// an internal error's text never reaches the client.
func Write(w http.ResponseWriter, err error) {
	apiErr := From(err)
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(apiErr.Status)
	_ = json.NewEncoder(w).Encode(Body{Error: Payload{Code: apiErr.Code, Message: apiErr.Message}})
}
