"""Build a deterministic 1x1 RGB classifier. This is not a trained medical model."""
from pathlib import Path
import onnx
from onnx import helper as h, TensorProto as T

def spec(name,c):
    return h.make_tensor_value_info(name,T.FLOAT,[1,c,256,256])
graph=h.make_graph([
    h.make_node("Conv",["rgb","weights","bias"],["logits"],kernel_shape=[1,1]),
    h.make_node("Sigmoid",["logits"],["score"])
],"WarmRegions",[spec("rgb",3)],[spec("score",1)],[
    h.make_tensor("weights",T.FLOAT,[1,3,1,1],[10.,-5.,-5.]),
    h.make_tensor("bias",T.FLOAT,[1],[-1.6])])
model=h.make_model(graph,opset_imports=[h.make_opsetid("",13)],ir_version=8)
onnx.checker.check_model(model)
onnx.save(model,Path(__file__).resolve().parents[1]/"app/src/main/assets/models/segmentation.onnx")
