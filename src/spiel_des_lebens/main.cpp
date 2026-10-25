// Conways Spiel des Lebens auf einem 100x100 Raster
//
// Kompilieren:  g++ -std=c++17 -O2 -o spiel_des_lebens main.cpp
// Starten:      ./spiel_des_lebens [generationen] [verzoegerung_ms] [fuellgrad_prozent]
//               z.B. ./spiel_des_lebens 500 80 30
//
// Regeln:
//  - Eine tote Zelle mit genau 3 lebenden Nachbarn wird geboren.
//  - Eine lebende Zelle mit 2 oder 3 lebenden Nachbarn bleibt am Leben.
//  - Alle anderen Zellen sterben bzw. bleiben tot.
// Die Raender sind verbunden (Torus), d.h. rechts geht es links weiter usw.

#include <chrono>
#include <cstdlib>
#include <iostream>
#include <random>
#include <string>
#include <thread>
#include <vector>

const int BREITE = 100;
const int HOEHE = 100;

using Raster = std::vector<std::vector<bool>>;

// Fuellt das Raster zufaellig mit lebenden Zellen
void zufaelligFuellen(Raster &raster, int fuellgradProzent)
{
  std::mt19937 generator(std::random_device{}());
  std::uniform_int_distribution<int> verteilung(0, 99);

  for (int y = 0; y < HOEHE; y++)
  {
    for (int x = 0; x < BREITE; x++)
    {
      raster[y][x] = verteilung(generator) < fuellgradProzent;
    }
  }
}

// Zaehlt die lebenden Nachbarn einer Zelle (Raender sind verbunden)
int nachbarnZaehlen(const Raster &raster, int x, int y)
{
  int anzahl = 0;
  for (int dy = -1; dy <= 1; dy++)
  {
    for (int dx = -1; dx <= 1; dx++)
    {
      if (dx == 0 && dy == 0)
      {
        continue;
      }
      int nx = (x + dx + BREITE) % BREITE;
      int ny = (y + dy + HOEHE) % HOEHE;
      if (raster[ny][nx])
      {
        anzahl++;
      }
    }
  }
  return anzahl;
}

// Berechnet die naechste Generation
Raster naechsteGeneration(const Raster &raster)
{
  Raster neu(HOEHE, std::vector<bool>(BREITE, false));

  for (int y = 0; y < HOEHE; y++)
  {
    for (int x = 0; x < BREITE; x++)
    {
      int nachbarn = nachbarnZaehlen(raster, x, y);
      if (raster[y][x])
      {
        neu[y][x] = (nachbarn == 2 || nachbarn == 3);
      }
      else
      {
        neu[y][x] = (nachbarn == 3);
      }
    }
  }
  return neu;
}

// Zaehlt alle lebenden Zellen
int lebendeZellen(const Raster &raster)
{
  int anzahl = 0;
  for (const auto &zeile : raster)
  {
    for (bool zelle : zeile)
    {
      if (zelle)
      {
        anzahl++;
      }
    }
  }
  return anzahl;
}

// Gibt das Raster aus. Damit 100 Zeilen auf den Bildschirm passen,
// werden jeweils zwei Zeilen mit Halbblock-Zeichen in einer Textzeile dargestellt.
void ausgabeRaster(const Raster &raster, int generation)
{
  std::string ausgabe;
  ausgabe += "\033[H"; // Cursor nach oben links

  for (int y = 0; y < HOEHE; y += 2)
  {
    for (int x = 0; x < BREITE; x++)
    {
      bool oben = raster[y][x];
      bool unten = (y + 1 < HOEHE) && raster[y + 1][x];

      if (oben && unten)
      {
        ausgabe += "█"; // █
      }
      else if (oben)
      {
        ausgabe += "▀"; // ▀
      }
      else if (unten)
      {
        ausgabe += "▄"; // ▄
      }
      else
      {
        ausgabe += ' ';
      }
    }
    ausgabe += '\n';
  }

  ausgabe += "Generation: " + std::to_string(generation) +
             "   Lebende Zellen: " + std::to_string(lebendeZellen(raster)) +
             "        \n";
  std::cout << ausgabe << std::flush;
}

int main(int argc, char *argv[])
{
  int generationen = 1000;
  int verzoegerungMs = 100;
  int fuellgradProzent = 25;

  if (argc > 1)
  {
    generationen = std::atoi(argv[1]);
  }
  if (argc > 2)
  {
    verzoegerungMs = std::atoi(argv[2]);
  }
  if (argc > 3)
  {
    fuellgradProzent = std::atoi(argv[3]);
  }

  Raster raster(HOEHE, std::vector<bool>(BREITE, false));
  zufaelligFuellen(raster, fuellgradProzent);

  std::cout << "\033[2J\033[?25l"; // Bildschirm leeren, Cursor ausblenden

  for (int generation = 0; generation <= generationen; generation++)
  {
    ausgabeRaster(raster, generation);
    raster = naechsteGeneration(raster);
    std::this_thread::sleep_for(std::chrono::milliseconds(verzoegerungMs));
  }

  std::cout << "\033[?25h"; // Cursor wieder einblenden
  return 0;
}
