package ptr

import (
	"testing"
	"time"
)

func TestNonZero_TheZeroValueIsNil(t *testing.T) {
	if NonZero("") != nil || NonZero(int32(0)) != nil || NonZero(time.Time{}) != nil {
		t.Error("NonZero of a zero value should be nil")
	}
	if p := NonZero("a"); p == nil || *p != "a" {
		t.Errorf("NonZero(\"a\") = %v, want a pointer to \"a\"", p)
	}
}

func TestDeref_NilIsTheZeroValue(t *testing.T) {
	if Deref[string](nil) != "" || Deref[int32](nil) != 0 {
		t.Error("Deref(nil) should be the zero value")
	}
	if Deref(To("a")) != "a" {
		t.Error("Deref(To(v)) should be v")
	}
}
