-- Filtres pandoc du rapport (sortie LaTeX).
--
--  * Code en ligne : une coupure de ligne est permise après chaque point et chaque barre
--    oblique, pour que les noms qualifiés (fr.univrouen.filesync.domain.port) et les URI
--    ne débordent pas dans la marge.
--  * Bloc de code avec un attribut include="chemin" : son contenu est lu dans ce fichier,
--    pour citer la DTD telle qu'elle est livrée.
--  * Bloc ::: petit : composé en petits caractères (tableaux de l'annexe) ; un titre n'y
--    reste jamais seul en bas de page.

local function latex()
  return FORMAT:match("latex") ~= nil
end

function Code(element)
  if not latex() or not element.text:find("[%./]") then
    return nil
  end
  local pieces = {}
  for word, separator in element.text:gmatch("([^%./]*)([%./]?)") do
    if word ~= "" or separator ~= "" then
      table.insert(pieces, pandoc.Code(word .. separator))
      if separator ~= "" then
        table.insert(pieces, pandoc.RawInline("latex", "\\allowbreak{}"))
      end
    end
  end
  return pieces
end

function CodeBlock(element)
  local path = element.attributes["include"]
  if path == nil then
    return nil
  end
  local file = io.open(path, "r")
  if file == nil then
    error("fichier introuvable : " .. path)
  end
  element.text = file:read("a"):gsub("%s+$", "")
  file:close()
  element.attributes["include"] = nil
  return element
end

function Div(element)
  if not latex() or not element.classes:includes("petit") then
    return nil
  end
  local blocks = { pandoc.RawBlock("latex", "\\begingroup\\footnotesize") }
  for _, block in ipairs(element.content) do
    if block.t == "Header" then
      -- un titre de paquetage ne reste jamais seul en bas de page
      table.insert(blocks, pandoc.RawBlock("latex", "\\needspace{8\\baselineskip}"))
    end
    table.insert(blocks, block)
  end
  table.insert(blocks, pandoc.RawBlock("latex", "\\endgroup"))
  return blocks
end
