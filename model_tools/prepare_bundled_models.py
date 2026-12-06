#!/usr/bin/env python3
import argparse
import json
import shutil
from pathlib import Path
from optimum.onnxruntime import ORTModelForSeq2SeqLM, ORTQuantizer
from optimum.onnxruntime.configuration import AutoQuantizationConfig
from transformers import AutoTokenizer

MODEL_PAIRS = {
    "en_th": "Helsinki-NLP/opus-mt-en-th",
    "ja_th": "Helsinki-NLP/opus-mt-ja-th",
    "zh_th": "Helsinki-NLP/opus-mt-zh-th",
    "ko_th": "Helsinki-NLP/opus-mt-ko-th",
}

def export_and_quantize_pair(pair_key: str, hf_model_id: str, output_dir: Path):
    print(f"=== Exporting {pair_key} ({hf_model_id}) ===")
    tmp_dir = Path(f"./tmp_{pair_key}")
    tmp_dir.mkdir(parents=True, exist_ok=True)

    model = ORTModelForSeq2SeqLM.from_pretrained(hf_model_id, export=True, use_cache=False)
    tokenizer = AutoTokenizer.from_pretrained(hf_model_id)
    model.save_pretrained(tmp_dir)
    tokenizer.save_pretrained(tmp_dir)

    qconfig = AutoQuantizationConfig.avx2(is_static=False, per_channel=False)
    for part, out_name in [
        ("encoder_model.onnx", f"{pair_key}_encoder_int8.onnx"),
        ("decoder_model.onnx", f"{pair_key}_decoder_int8.onnx"),
    ]:
        quantizer = ORTQuantizer.from_pretrained(tmp_dir, file_name=part)
        quantizer.quantize(save_dir=tmp_dir / "quant", quantization_config=qconfig)
        quantized_file = tmp_dir / "quant" / part.replace(".onnx", "_quantized.onnx")
        shutil.copy2(quantized_file, output_dir / out_name)

    vocab = tokenizer.get_vocab()
    vocab_payload = {
        "pad_token_id": tokenizer.pad_token_id or 0,
        "eos_token_id": tokenizer.eos_token_id or 1,
        "unk_token_id": tokenizer.unk_token_id or 2,
        "decoder_start_token_id": getattr(model.config, "decoder_start_token_id", tokenizer.pad_token_id or 0),
        "vocab": vocab
    }
    with open(output_dir / f"vocab_{pair_key}.json", "w", encoding="utf-8") as f:
        json.dump(vocab_payload, f, ensure_ascii=False)

    shutil.rmtree(tmp_dir, ignore_errors=True)

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--output", default="../app/src/main/assets/models")
    args = parser.parse_args()
    out_dir = Path(args.output)
    out_dir.mkdir(parents=True, exist_ok=True)
    for pair_key, hf_id in MODEL_PAIRS.items():
        export_and_quantize_pair(pair_key, hf_id, out_dir)

if __name__ == "__main__":
    main()
