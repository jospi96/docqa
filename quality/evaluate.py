#!/usr/bin/env python3
"""Prova docqa con i modelli veri sui PDF di quality/pdf e stampa i risultati.

Serve l'applicazione avviata con Ollama e le registrazioni aperte. Usa solo la libreria standard.
Uso: python3 quality/evaluate.py [indirizzo]
"""
import http.cookiejar
import json
import pathlib
import random
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
PDFS = sorted((pathlib.Path(__file__).parent / "pdf").glob("*.pdf"))

# Domanda, espressione che la risposta deve contenere, (parte del nome del PDF, pagina) attesi tra i passaggi
QUESTIONS = [
    ("Da dove proviene l'ossigeno liberato dalla fotosintesi?", r"acqua", ("Biologia", 2)),
    ("Dove avviene la glicolisi?", r"citoplasma", ("Biologia", 3)),
    ("Quante molecole di ATP si ottengono con la fermentazione da una molecola di glucosio?", r"\b(2|due)\b", ("Biologia", 3)),
    ("Che differenza c'è tra calore e temperatura?", r"particelle|agita", ("Fisica", 1)),
    ("In quali modi si trasmette il calore?", r"conduzione.*convezione.*irraggiamento", ("Fisica", 2)),
    ("Che cosa afferma il primo principio della termodinamica?", r"non si crea", ("Fisica", 1)),
    ("Chi ha scoperto il DNA?", r"non trovo", None),
    ("Qual è la capitale dell'Australia?", r"non trovo", None),
]

jar = http.cookiejar.CookieJar()
opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))


def call(method, path, body=None, form=None, upload=None):
    data, headers = None, {}
    token = next((c.value for c in jar if c.name == "XSRF-TOKEN"), None)
    if token:
        headers["X-XSRF-TOKEN"] = token
    if body is not None:
        data, headers["Content-Type"] = json.dumps(body).encode(), "application/json"
    if form is not None:
        data = urllib.parse.urlencode(form).encode()
    if upload is not None:
        boundary = "docqa-prova"
        head = f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{upload.name}"\r\n'
        data = (head + "Content-Type: application/pdf\r\n\r\n").encode() + upload.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
        headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
    request = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    try:
        with opener.open(request, timeout=900) as response:
            text = response.read().decode()
    except urllib.error.HTTPError as error:
        raise RuntimeError(f"{path}: {error.code} {error.read().decode()}") from None
    return json.loads(text) if text else None


def title(text):
    print(f"\n===== {text}", flush=True)


def wait_until_studied():
    while True:
        documents = call("GET", "/api/documents")["documents"]
        if all(d["learned"] == d["chunks"] for d in documents):
            return
        time.sleep(3)


def questions():
    title("Domande")
    correct = 0
    for question, expected, source in QUESTIONS:
        started = time.time()
        result = call("POST", "/api/questions", {"question": question})
        found = source is None or any(source[0] in s["filename"] and s["page"] == source[1] for s in result["sources"])
        ok = bool(re.search(expected, result["answer"], re.I | re.S))
        correct += ok
        print(f"[{'ok' if ok else 'ERRATA'}{'' if found else ', PASSAGGIO NON TROVATO'}] {question} ({time.time() - started:.0f}s)")
        print("    " + result["answer"].replace("\n", "\n    "), flush=True)
    print(f"Risposte corrette: {correct} su {len(QUESTIONS)}")


def quiz(rounds):
    title("Interrogazione")
    wrong = "La fotosintesi avviene nel cervello dei pesci."
    good = bad = 0
    for _ in range(rounds):
        # La soluzione si vede con una risposta vuota: poi la si usa come risposta giusta
        question = call("POST", "/api/quiz", {})
        solution = call("POST", f"/api/quiz/{question['id']}/answer", {"answer": ""})["expectedAnswer"]
        right = call("POST", f"/api/quiz/{question['id']}/answer", {"answer": solution})
        false = call("POST", f"/api/quiz/{question['id']}/answer", {"answer": wrong})
        good += right["verdict"] == "CORRETTA"
        bad += false["verdict"] == "SBAGLIATA"
        print(f"D: {question['question']}\n   R: {solution}")
        print(f"   giusta -> {right['verdict']}: {right['comment']}\n   assurda -> {false['verdict']}: {false['comment']}", flush=True)
    print(f"Giuste riconosciute: {good} su {rounds}. Assurde riconosciute: {bad} su {rounds}")


def concept_map(body, name):
    title("Mappa: " + name)
    started = time.time()
    result = call("POST", "/api/maps", body)
    names = {n["id"]: n["name"] for n in result["content"]["nodes"]}
    for edge in result["content"]["edges"]:
        print(f"  {names[edge['source']]} --[{edge['label']}]--> {names[edge['target']]}")
    print("  concetti:", ", ".join(names.values()))
    long = [n for n in names.values() if len(n.split()) > 4]
    print(f"Concetti: {len(names)}, troppo lunghi: {len(long)} ({time.time() - started:.0f}s)", flush=True)


def graph():
    title("Schema neurale")
    data = call("GET", "/api/concepts")
    names = {n["id"]: n["name"] for n in data["nodes"]}
    print("In più PDF:", ", ".join(n["name"] for n in data["nodes"] if n["documents"] > 1))
    print("Tutti:", ", ".join(names.values()))
    for edge in data["edges"]:
        print(f"  {names[edge['source']]} --[{edge['label']}]--> {names[edge['target']]}")


def main():
    account = {"username": f"prova{random.randrange(10**9)}", "password": "password-di-prova"}
    call("GET", "/api/auth/me")
    call("POST", "/api/auth/register", account)
    call("POST", "/api/auth/login", form=account)
    call("GET", "/api/auth/me")
    started = time.time()
    for pdf in PDFS:
        call("POST", "/api/documents", upload=pdf)
    wait_until_studied()
    print(f"Studio di {len(PDFS)} PDF: {time.time() - started:.0f}s")
    graph()
    documents = {d["filename"].split(" ")[0]: d["id"] for d in call("GET", "/api/documents")["documents"]}
    concept_map({"topic": "fotosintesi"}, "argomento fotosintesi")
    concept_map({"documentId": documents["Biologia"]}, "PDF di biologia")
    concept_map({"documentId": documents["Fisica"]}, "PDF di fisica")
    questions()
    quiz(6)


main()
