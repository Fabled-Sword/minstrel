// Package ptr converts between plain values and the pointers sqlc uses for
// nullable columns (sqlc.yaml sets emit_pointers_for_null_types), such as
// *string, *int32 and *time.Time. A nil pointer is SQL NULL.
package ptr

// To returns a pointer to v, for a nullable column that is always set here.
func To[T any](v T) *T { return &v }

// NonZero returns a pointer to v, or nil when v is its type's zero value, so
// an empty string or an unset time is stored as NULL rather than as "" or
// year 1.
func NonZero[T comparable](v T) *T {
	var zero T
	if v == zero {
		return nil
	}
	return &v
}

// Deref returns the value p points to, or the zero value when p is nil.
func Deref[T any](p *T) T {
	if p == nil {
		var zero T
		return zero
	}
	return *p
}
