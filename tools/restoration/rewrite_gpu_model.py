"""Rewrite InstructIR pixel shuffles and channel means for the LiteRT GPU delegate."""
from __future__ import annotations

import argparse
from collections import Counter
from pathlib import Path

import flatbuffers
import numpy as np
from tensorflow.lite.python import schema_py_generated as schema


def _constant(model: schema.ModelT, value: np.ndarray, name: str) -> int:
    graph = model.subgraphs[0]
    buffer = schema.BufferT()
    buffer.data = np.frombuffer(value.astype('<f4', copy=False).tobytes(), dtype=np.uint8)
    tensor = schema.TensorT()
    tensor.name = name.encode()
    tensor.type = schema.TensorType.FLOAT32
    tensor.shape = list(value.shape)
    tensor.hasRank = True
    tensor.buffer = len(model.buffers)
    model.buffers.append(buffer)
    graph.tensors.append(tensor)
    return len(graph.tensors) - 1


def _rewrite_channel_means(model: schema.ModelT, uses: Counter[int]) -> None:
    graph = model.subgraphs[0]
    builtin = schema.BuiltinOperator
    codes = [code.builtinCode for code in model.operatorCodes]
    weights: dict[int, int] = {}
    bias = _constant(model, np.zeros(1, dtype=np.float32), 'channel_mean_bias')
    ops = graph.operators
    for i in reversed(range(len(ops))):
        op = ops[i]
        if codes[op.opcodeIndex] != builtin.MEAN:
            continue
        src, axes = map(int, op.inputs)
        axis_data = model.buffers[graph.tensors[axes].buffer].data
        dims = np.frombuffer(axis_data, dtype='<i4').tolist()
        if sorted(dims) == [1, 2]:
            continue
        if dims != [3] or graph.tensors[src].type != schema.TensorType.FLOAT32:
            raise ValueError(f'Unexpected mean at operator {i}')
        batch, height, width, channels = map(int, graph.tensors[src].shape)
        shape = [batch, height, width, 1]
        if not op.builtinOptions.keepDims:
            # Keep variance, epsilon addition and sqrt in NHWC; remove the final unsqueeze.
            chain = ops[i:i + 4]
            if [codes[x.opcodeIndex] for x in chain] != [builtin.MEAN, builtin.ADD, builtin.SQRT, builtin.RESHAPE]:
                raise ValueError('Unexpected variance calculation')
            for prev, following in zip(chain, chain[1:]):
                edge = int(prev.outputs[0])
                if uses[edge] != 1 or edge != following.inputs[0] or list(graph.tensors[edge].shape) != shape[:3]:
                    raise ValueError('Unexpected variance intermediate')
            if len(graph.tensors[chain[1].inputs[1]].shape) != 0 or list(graph.tensors[chain[3].outputs[0]].shape) != shape:
                raise ValueError('Unexpected variance broadcast or reshape')
            for prev in chain[:2]:
                graph.tensors[prev.outputs[0]].shape = shape
            chain[2].outputs = chain[3].outputs
            del ops[i + 3]
        if list(graph.tensors[op.outputs[0]].shape) != shape:
            raise ValueError('Channel mean must have a singleton output channel')
        # A 1x1 convolution with equal coefficients averages channels at each pixel.
        if channels not in weights:
            kernel = np.full((1, 1, 1, channels), 1 / channels, dtype=np.float32)
            weights[channels] = _constant(model, kernel, f'channel_mean_{channels}')
        op.opcodeIndex = codes.index(builtin.CONV_2D)
        op.inputs = [src, weights[channels], bias]
        op.builtinOptionsType = schema.BuiltinOptions.Conv2DOptions
        op.builtinOptions = schema.Conv2DOptionsT()
        op.builtinOptions.strideH = op.builtinOptions.strideW = 1
        op.builtinOptions.padding = schema.Padding.VALID


def rewrite(source: bytes) -> bytes:
    model = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(source, 0))
    graph = model.subgraphs[0]
    ops = graph.operators
    builtin = schema.BuiltinOperator
    pattern = [builtin.CONV_2D] + [builtin.TRANSPOSE, builtin.RESHAPE] * 3 + [builtin.TRANSPOSE]
    codes = [model.operatorCodes[op.opcodeIndex].builtinCode for op in ops]
    uses = Counter(int(tensor) for op in ops for tensor in op.inputs)
    uses.update(int(tensor) for tensor in graph.outputs)
    buffers = Counter(tensor.buffer for tensor in graph.tensors)
    starts = [i for i in range(len(ops) - 7) if codes[i:i + 8] == pattern]
    if len(starts) != 4:
        raise ValueError(f"Expected four InstructIR decoder shuffles, found {len(starts)}")

    opcode = schema.OperatorCodeT()
    opcode.builtinCode = opcode.deprecatedBuiltinCode = builtin.DEPTH_TO_SPACE
    model.operatorCodes.append(opcode)
    for i in reversed(starts):
        chain = ops[i:i + 8]
        conv = chain[0]
        src, dst = int(conv.outputs[0]), int(chain[-1].outputs[0])
        batch, height, width, channels = map(int, graph.tensors[src].shape)
        depth = channels // 4
        if batch != 1 or channels % 4 or list(graph.tensors[dst].shape) != [1, height * 2, width * 2, depth]:
            raise ValueError("Unexpected decoder input or output shape")
        expected = ([0, 3, 1, 2], [depth, 2, 2, height * width], [0, 1, 3, 2],
                    [depth, 2, height, width * 2], [0, 2, 1, 3], [1, depth, height * 2, width * 2],
                    [0, 2, 3, 1])
        for previous, op, layout in zip(chain, chain[1:], expected):
            edge = int(previous.outputs[0])
            data = model.buffers[graph.tensors[int(op.inputs[1])].buffer].data
            if int(op.inputs[0]) != edge or uses[edge] != 1 or np.frombuffer(data, dtype="<i4").tolist() != layout:
                raise ValueError("Unexpected decoder shuffle layout or shared intermediate")

        # PyTorch orders channels [c, dy, dx]; TFLite expects [dy, dx, c].
        order = np.arange(channels).reshape(depth, 4).T.ravel()
        for index in conv.inputs[1:]:
            tensor = graph.tensors[int(index)]
            buffer = model.buffers[tensor.buffer]
            if uses[int(index)] != 1 or buffers[tensor.buffer] != 1 or tensor.type != schema.TensorType.FLOAT32:
                raise ValueError("Expected unshared FP32 convolution weights and bias")
            data = np.frombuffer(buffer.data, dtype="<f4").reshape(tensor.shape)
            buffer.data = np.frombuffer(np.ascontiguousarray(data[order]).tobytes(), dtype=np.uint8)

        shuffle = schema.OperatorT()
        shuffle.opcodeIndex = len(model.operatorCodes) - 1
        shuffle.inputs, shuffle.outputs = [src], [dst]
        shuffle.builtinOptionsType = schema.BuiltinOptions.DepthToSpaceOptions
        shuffle.builtinOptions = schema.DepthToSpaceOptionsT()
        shuffle.builtinOptions.blockSize = 2
        ops[i + 1:i + 8] = [shuffle]

    _rewrite_channel_means(model, uses)
    builder = flatbuffers.Builder(len(source))
    builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
    return bytes(builder.Output())


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    rewritten = rewrite(args.source.read_bytes())
    with args.output.open("xb") as output:
        output.write(rewritten)


if __name__ == "__main__":
    main()
