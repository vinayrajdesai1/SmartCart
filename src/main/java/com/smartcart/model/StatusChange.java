package com.smartcart.model;

/** One row of an order's tracking timeline. */
public record StatusChange(String status, String label, String changedAt, String note) {
}
