#!/usr/bin/env python3
"""Counts subgraph operators in a TFLite flatbuffer without third-party dependencies.

Usage:
    python3 tools/count_tflite_ops.py models/restoration/instructir-7d-fp32.tflite

The probe's total op count constant is 1387, verified with this script against
models/restoration/instructir-7d-fp32.tflite. Re-run it if the model is re-exported.
"""

import struct
import sys


def read_u16(data, offset):
    return struct.unpack_from('<H', data, offset)[0]


def read_u32(data, offset):
    return struct.unpack_from('<I', data, offset)[0]


def read_i32(data, offset):
    return struct.unpack_from('<i', data, offset)[0]


def table(data, position):
    """Returns (table position, field offsets) for a flatbuffer table."""
    vtable = position - read_i32(data, position)
    fields = [read_u16(data, vtable + 4 + 2 * index)
              for index in range((read_u16(data, vtable) - 4) // 2)]
    return position, fields


def field(data, table_position, fields, index):
    if index >= len(fields) or fields[index] == 0:
        return None
    return table_position + fields[index]


def vector(data, field_position):
    start = field_position + read_u32(data, field_position)
    return start + 4, read_u32(data, start)


def main():
    if len(sys.argv) != 2:
        sys.exit('usage: count_tflite_ops.py <model.tflite>')
    with open(sys.argv[1], 'rb') as model_file:
        data = model_file.read()

    root, root_fields = table(data, read_u32(data, 0))
    subgraphs = field(data, root, root_fields, 2)  # Model.subgraphs
    if subgraphs is None:
        sys.exit('model has no subgraphs field')
    subgraph_vector, subgraph_count = vector(data, subgraphs)
    if subgraph_count < 1:
        sys.exit('model has no subgraphs')
    subgraph = subgraph_vector + read_u32(data, subgraph_vector)
    subgraph_position, subgraph_fields = table(data, subgraph)
    operators = field(data, subgraph_position, subgraph_fields, 3)  # SubGraph.operators
    if operators is None:
        sys.exit('first subgraph has no operators field')
    _, operator_count = vector(data, operators)
    print(operator_count)


if __name__ == '__main__':
    main()
