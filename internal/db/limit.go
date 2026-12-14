package db

import "math"

// BatchLimit turns a stage's batch size into a SQL LIMIT. A negative size
// means the whole backlog, so it becomes the largest LIMIT a query takes;
// a size too large for one is capped the same way.
func BatchLimit(n int) int32 {
	if n < 0 || n > math.MaxInt32 {
		return math.MaxInt32
	}
	return int32(n)
}
